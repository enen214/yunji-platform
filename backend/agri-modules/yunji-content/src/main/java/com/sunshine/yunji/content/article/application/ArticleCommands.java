package com.sunshine.yunji.content.article.application;

import com.sunshine.yunji.content.identity.application.Actors;
import com.sunshine.yunji.content.shared.*;
import jakarta.validation.constraints.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.*;

@Service
public class ArticleCommands {
    private final Db db;private final Actors actors;
    public ArticleCommands(Db db,Actors actors){this.db=db;this.actors=actors;}
    public record Draft(@NotBlank @Size(max=255) String title,@Size(max=1000) String summary,@NotBlank @Size(max=100000) String richText,@Size(max=150) String sourceName,@Size(max=500) String sourceUrl,@NotBlank String contentType,Instant effectiveFrom,Instant effectiveTo,List<Long> categoryIds,List<Long> organizationIds,List<Long> keywordIds,@Size(max=500) String changeSummary,int expectedVersion){}
    public record Transition(@Positive long versionId,@Min(0) int expectedVersion,@NotBlank String action,@Size(max=1000) String comment){}
    private Timestamp time(Instant t){return t==null?null:Timestamp.from(t);}
    private Map<String,Object> lock(long id,Actors.Staff a){var row=db.one("SELECT * FROM article WHERE id=? AND tenant_id='000000' AND deleted_at IS NULL FOR UPDATE",id);actors.articleScope(a,row);return row;}
    private void expected(Map<String,Object> row,int expected){BusinessException.require(Db.number(row.get("lockVersion"))==expected,409,"内容已变化，请刷新后重试");}
    private List<Long> references(List<Long> ids,String table){
        if(ids==null)return List.of();BusinessException.require(ids.size()<=30&&new HashSet<>(ids).size()==ids.size(),422,"标签过多或重复");
        for(Long id:ids)db.one("SELECT id FROM "+table+" WHERE id=? AND tenant_id='000000' AND status='ENABLED' AND deleted_at IS NULL",id);
        return List.copyOf(ids);
    }
    private Map<String,Object> snapshot(Draft b){
        BusinessException.require(Set.of("BASIC","ACTIVITY","REVIEW","GUIDE","RESOURCE").contains(b.contentType),422,"内容类型错误");
        BusinessException.require(b.effectiveFrom==null||b.effectiveTo==null||b.effectiveTo.isAfter(b.effectiveFrom),422,"有效期顺序错误");
        BusinessException.require(b.sourceUrl==null||b.sourceUrl.isBlank()||b.sourceUrl.matches("https?://[^\\s]+"),422,"来源URL只允许HTTP(S)");
        var ks=references(b.keywordIds,"keyword");
        for(Long k:ks)BusinessException.require(db.count("SELECT COUNT(*) FROM keyword k JOIN keyword_blacklist b ON k.normalized_name=b.normalized_name AND k.tenant_id=b.tenant_id WHERE k.id=?",k)==0,422,"关键词已列入黑名单");
        return Map.of("categoryIds",references(b.categoryIds,"content_category"),"organizationIds",references(b.organizationIds,"organization"),"keywordIds",ks);
    }
    @Transactional public Map<String,Object> create(Draft b){
        var a=actors.staff();a.require("yunji:article:write");var relations=snapshot(b);long id=db.id();
        db.update("INSERT INTO article(id,title,content_type,created_by,created_dept_id) VALUES(?,?,?,?,?)",id,b.title,b.contentType,a.id(),a.department());
        append(id,b,relations,a);db.audit(a.id(),"STAFF","DRAFT_CREATE","ARTICLE",id,Map.of("title",b.title));return detail(id);
    }
    @Transactional public Map<String,Object> edit(long id,Draft b){
        var a=actors.staff();a.require("yunji:article:write");var row=lock(id,a);expected(row,b.expectedVersion);
        if(row.get("submittedVersionId")!=null)throw new BusinessException(409,"提交中的版本需要先撤回");
        append(id,b,snapshot(b),a);db.audit(a.id(),"STAFF","DRAFT_EDIT","ARTICLE",id,Map.of("title",b.title));return detail(id);
    }
    private void append(long article,Draft b,Map<String,Object> relations,Actors.Staff a){
        int n=(int)db.count("SELECT COALESCE(MAX(version_no),0)+1 FROM article_version WHERE article_id=?",article);long version=db.id();
        db.update("INSERT INTO article_version(id,article_id,version_no,title,summary,rich_text,source_name,source_url,content_type,effective_from,effective_to,relation_snapshot,change_summary,created_by) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",version,article,n,b.title,b.summary,Jsoup.clean(b.richText,Safelist.basic()),b.sourceName,b.sourceUrl,b.contentType,time(b.effectiveFrom),time(b.effectiveTo),db.json(relations),b.changeSummary,a.id());
        db.update("UPDATE article SET latest_version_id=?,version_no=?,lock_version=lock_version+1,updated_by=? WHERE id=?",version,n,a.id(),article);
    }
    @Transactional public Map<String,Object> transition(long id,Transition b){
        var a=actors.staff();String action=b.action.toUpperCase(Locale.ROOT);
        a.require(switch(action){case "APPROVE","REJECT"->"yunji:article:review";case "PUBLISH","OFFLINE"->"yunji:article:publish";default->"yunji:article:write";});
        var row=lock(id,a);expected(row,b.expectedVersion);var version=db.one("SELECT * FROM article_version WHERE article_id=? AND id=? FOR UPDATE",id,b.versionId);String state=version.get("reviewState").toString();
        switch(action){
            case "SUBMIT" -> {
                BusinessException.require(Objects.equals(row.get("latestVersionId"),Long.toString(b.versionId))&&Set.of("DRAFT","WITHDRAWN").contains(state)&&row.get("submittedVersionId")==null,409,"只能提交最新待编辑版本");
                db.update("UPDATE article_version SET review_state='SUBMITTED',submitted_at=UTC_TIMESTAMP() WHERE id=?",b.versionId);
                db.update("UPDATE article SET submitted_version_id=? WHERE id=?",b.versionId,id);
            }
            case "WITHDRAW" -> {
                exact(row,b,state,"SUBMITTED");db.update("UPDATE article_version SET review_state='WITHDRAWN' WHERE id=?",b.versionId);
                db.update("UPDATE article SET submitted_version_id=NULL WHERE id=?",id);
            }
            case "APPROVE","REJECT" -> {
                exact(row,b,state,"SUBMITTED");BusinessException.require(a.admin()||!Objects.equals(version.get("createdBy"),Long.toString(a.id())),403,"审核人与作者应分离");
                if(action.equals("REJECT"))Db.text(b.comment,1000);
                db.update("UPDATE article_version SET review_state=?,decided_at=UTC_TIMESTAMP() WHERE id=?",action.equals("APPROVE")?"APPROVED":"REJECTED",b.versionId);
                if(action.equals("REJECT"))db.update("UPDATE article SET submitted_version_id=NULL WHERE id=?",id);
            }
            case "PUBLISH" -> {
                exact(row,b,state,"APPROVED");publish(id,version);
                db.event("ARTICLE",id,"ARTICLE_PUBLISHED",Map.of("articleId",Long.toString(id),"versionId",Long.toString(b.versionId)));
            }
            case "OFFLINE" -> {
                BusinessException.require("PUBLISHED".equals(row.get("status"))&&Objects.equals(row.get("currentVersionId"),Long.toString(b.versionId)),409,"只能下线当前发布版本");
                db.update("UPDATE article SET status='OFFLINE',offline_at=UTC_TIMESTAMP() WHERE id=?",id);db.event("ARTICLE",id,"ARTICLE_OFFLINE",Map.of("articleId",Long.toString(id)));
            }
            default -> throw new BusinessException(422,"未知状态转换");
        }
        db.update("UPDATE article SET lock_version=lock_version+1,updated_by=? WHERE id=?",a.id(),id);
        db.update("INSERT INTO article_review(id,article_id,version_id,action,comment,operator_id,operator_dept_id) VALUES(?,?,?,?,?,?,?)",db.id(),id,b.versionId,action,b.comment,a.id(),a.department());
        db.audit(a.id(),"STAFF",action,"ARTICLE",id,Map.of("versionId",Long.toString(b.versionId)));return detail(id);
    }
    private void exact(Map<String,Object> row,Transition b,String state,String expected){BusinessException.require(Objects.equals(row.get("submittedVersionId"),Long.toString(b.versionId))&&state.equals(expected),409,"审核版本或状态不匹配");}
    @SuppressWarnings("unchecked") private void publish(long id,Map<String,Object> v){
        var rel=db.object(v.get("relationSnapshot").toString());
        for(var pair:List.of(new String[]{"categoryIds","content_category","article_category_rel","category_id"},new String[]{"organizationIds","organization","article_organization_rel","organization_id"},new String[]{"keywordIds","keyword","article_keyword_rel","keyword_id"})){
            List<Long> ids=((List<Object>)rel.get(pair[0])).stream().map(Db::number).toList();references(ids,pair[1]);
            db.update("DELETE FROM "+pair[2]+" WHERE article_id=?",id);for(long target:ids)db.update("INSERT INTO "+pair[2]+"(article_id,"+pair[3]+") VALUES(?,?)",id,target);
        }
        db.update("UPDATE article SET title=?,summary=?,source_name=?,source_url=?,content_type=?,effective_from=?,effective_to=?,status='PUBLISHED',current_version_id=?,submitted_version_id=NULL,published_at=UTC_TIMESTAMP(),offline_at=NULL WHERE id=?",v.get("title"),v.get("summary"),v.get("sourceName"),v.get("sourceUrl"),v.get("contentType"),v.get("effectiveFrom")==null?null:time(Instant.parse(v.get("effectiveFrom").toString())),v.get("effectiveTo")==null?null:time(Instant.parse(v.get("effectiveTo").toString())),v.get("id"),id);
    }
    public List<Map<String,Object>> list(){var a=actors.staff();a.require("yunji:article:read");return a.admin()?db.rows("SELECT * FROM article WHERE tenant_id='000000' AND deleted_at IS NULL ORDER BY updated_at DESC,id DESC LIMIT 200"):db.rows("SELECT a.* FROM article a WHERE a.tenant_id='000000' AND a.deleted_at IS NULL AND (a.created_by=? OR EXISTS(SELECT 1 FROM staff_scope s WHERE s.user_id=? AND s.department_id=a.created_dept_id)) ORDER BY a.updated_at DESC,a.id DESC LIMIT 200",a.id(),a.id());}
    public Map<String,Object> detail(long id){var a=actors.staff();a.require("yunji:article:read");var row=db.one("SELECT * FROM article WHERE id=? AND tenant_id='000000' AND deleted_at IS NULL",id);actors.articleScope(a,row);row.put("versions",db.rows("SELECT * FROM article_version WHERE article_id=? ORDER BY version_no DESC",id));row.put("reviews",db.rows("SELECT * FROM article_review WHERE article_id=? ORDER BY created_at,id",id));return row;}
    @Transactional public Map<String,Object> replace(long old,long newer){
        var a=actors.staff();a.require("yunji:article:publish");BusinessException.require(old!=newer,422,"不能替换自身");
        db.one("SELECT tenant_id FROM article_replacement_guard WHERE tenant_id='000000' FOR UPDATE");
        var source=lock(old,a);lock(newer,a);
        BusinessException.require(source.get("currentVersionId")!=null,409,"只能替换曾发布的资讯");
        db.one("SELECT a.id FROM article a WHERE "+ArticleAccess.VISIBLE+" AND a.id=?",newer);
        BusinessException.require(db.count("SELECT COUNT(*) FROM article_replacement WHERE old_article_id=? AND status='RESOLVED'",old)==0,409,"资讯已有替换目标");
        long cursor=newer;var seen=new HashSet<Long>();seen.add(old);
        for(int depth=0;;depth++){
            BusinessException.require(depth<32&&seen.add(cursor),409,"替换关系不能成环或超过32层");
            var edges=db.rows("SELECT new_article_id FROM article_replacement WHERE old_article_id=? AND status='RESOLVED'",cursor);
            if(edges.isEmpty())break;cursor=Db.number(edges.get(0).get("newArticleId"));
        }
        db.update("INSERT INTO article_replacement(id,old_article_id,new_article_id,status,created_by,resolved_by,resolved_at) VALUES(?,?,?,'RESOLVED',?,?,UTC_TIMESTAMP())",db.id(),old,newer,a.id(),a.id());
        db.update("UPDATE article SET status='OFFLINE',lock_version=lock_version+1,offline_at=UTC_TIMESTAMP() WHERE id=?",old);
        db.audit(a.id(),"STAFF","REPLACE","ARTICLE",old,Map.of("newArticleId",Long.toString(newer)));return Map.of("oldArticleId",Long.toString(old),"newArticleId",Long.toString(newer));
    }
}
