package com.sunshine.yunji.content.article.application;

import com.sunshine.yunji.content.identity.application.Actors;
import com.sunshine.yunji.content.shared.*;
import jakarta.validation.constraints.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;

/** Direct publication. Existing content IDs remain stable for delivery/read ledgers. */
@Service
public class ArticleCommands {
    private final Db db;private final Actors actors;private final com.sunshine.yunji.content.notification.application.ReminderTrackingService reminders;
    public ArticleCommands(Db db,Actors actors,com.sunshine.yunji.content.notification.application.ReminderTrackingService reminders){this.db=db;this.actors=actors;this.reminders=reminders;}
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON=new com.fasterxml.jackson.databind.ObjectMapper();
    /**
     * 发布用的规范化：先校验并规范化，再按标点切句固化句子边界（方案 §1.3），
     * 切完重新校验一次——切句是纯增量变换，切坏了必须当场暴露，不能把坏文档发出去。
     */
    private static String publishableLayout(String raw){
        String canonical=canonicalLayout(raw);
        if(canonical==null)return null;
        var split=com.sunshine.yunji.content.article.domain.GuideSentenceSplitter.split(canonical);
        String out=com.sunshine.yunji.content.article.domain.GuideLayoutCanonicalizer.canonicalize(split.layout());
        var check=com.sunshine.yunji.content.article.domain.GuideLayoutValidator.validate(out);
        if(!check.ok()){var first=check.blocking().get(0);throw new BusinessException(422,"[SPLIT_"+first.rule()+"] "+first.message());}
        return out;
    }
    /** 攻略自由排版：规范化后校验。空串视为未提供；有阻断项直接 422，不写半成品。 */
    private static String canonicalLayout(String raw){
        if(raw==null||raw.isBlank())return null;
        String canonical=com.sunshine.yunji.content.article.domain.GuideLayoutCanonicalizer.canonicalize(raw);
        var result=com.sunshine.yunji.content.article.domain.GuideLayoutValidator.validate(canonical);
        if(!result.ok()){var first=result.blocking().get(0);throw new BusinessException(422,"["+first.rule()+"] "+first.message());}
        return canonical;
    }
    /** 只读预览：校验 + 编译 StylePlan，不落库、不影响指纹；顺带告诉编辑器发布时会切出多少句。 */
    public Map<String,Object> previewGuideLayout(String raw){ return previewGuideLayout(raw,false); }

    /**
     * @param dedupe 强制用去重形状（planVersion=2）编译一次，只用于「演练」——
     *               发布走的还是系统属性决定的默认形状，这里不影响任何写库行为。
     */
    public Map<String,Object> previewGuideLayout(String raw,boolean dedupe){
        actors.staff();
        String canonical=canonicalLayout(raw);
        BusinessException.require(canonical!=null,422,"排版文档不能为空");
        var split=com.sunshine.yunji.content.article.domain.GuideSentenceSplitter.split(canonical);
        var result=new LinkedHashMap<String,Object>();
        result.put("layout",canonical);
        result.put("plan",com.sunshine.yunji.content.article.domain.GuideStyleCompiler.compile(canonical,dedupe));
        result.put("publishPlan",com.sunshine.yunji.content.article.domain.GuideStyleCompiler.compile(split.layout()));
        result.put("sentenceCount",split.before());
        result.put("publishedSentenceCount",split.after());
        result.put("splitCount",split.split());
        return result;
    }
    /** 从排版文档取正文纯文本（按 readingOrder，缺省按 order），供搜索与老客户端降级显示。 */
    private static String plainFromLayout(String layout){
        try{
            var root=JSON.readTree(layout);
            var sentences=root.get("sentences");
            if(sentences==null||!sentences.isArray())return "";
            Map<String,String> byId=new LinkedHashMap<>();
            Map<String,Integer> order=new LinkedHashMap<>();
            for(var s:sentences){String id=s.path("id").asText("");if(id.isEmpty())continue;byId.put(id,s.path("text").asText(""));order.put(id,s.path("order").asInt(byId.size()));}
            List<String> ids=new ArrayList<>();
            var readOrder=root.get("readingOrder");
            if(readOrder!=null&&readOrder.isArray())for(var n:readOrder){String id=n.asText("");if(byId.containsKey(id))ids.add(id);}
            if(ids.isEmpty()){ids.addAll(byId.keySet());ids.sort(Comparator.comparingInt(order::get));}
            StringBuilder sb=new StringBuilder();
            for(String id:ids){String text=byId.get(id);if(text==null||text.isBlank())continue;sb.append("<p>").append(org.jsoup.nodes.Entities.escape(text)).append("</p>");}
            return sb.toString();
        }catch(Exception e){return "";}
    }
    private static final String REPLACEMENT_TAIL = "WITH RECURSIVE replacement_chain AS ("
        +"SELECT r.old_article_id root,r.new_article_id tail,1 depth FROM article_replacement r WHERE r.status='RESOLVED' AND r.id=(SELECT r2.id FROM article_replacement r2 WHERE r2.old_article_id=r.old_article_id AND r2.status='RESOLVED' ORDER BY r2.resolved_at DESC,r2.id DESC LIMIT 1) "
        +"UNION ALL "
        +"SELECT c.root,r.new_article_id,c.depth+1 FROM replacement_chain c JOIN article_replacement r ON r.old_article_id=c.tail AND r.status='RESOLVED' WHERE c.depth<32 AND r.id=(SELECT r2.id FROM article_replacement r2 WHERE r2.old_article_id=c.tail AND r2.status='RESOLVED' ORDER BY r2.resolved_at DESC,r2.id DESC LIMIT 1)"
        +"), replacement_tail AS (SELECT root,tail,ROW_NUMBER() OVER(PARTITION BY root ORDER BY depth DESC) rn FROM replacement_chain) ";
    public record Draft(@NotBlank @Size(max=255) String title,@Size(max=1000) String summary,@Size(max=100000) String richText,@Size(max=150) String sourceName,@Size(max=500) String sourceUrl,@NotBlank String contentType,Instant effectiveFrom,Instant effectiveTo,List<Long> categoryIds,List<Long> keywordIds,@Size(max=500) String changeSummary,Boolean pinned,Integer contentWeight,/* hotWeight 是 hotDays 的兼容别名，不是独立权重 */Integer hotWeight,@Size(max=30000) String interpretation,@Size(max=100000) String originalText,String carrierType,int expectedVersion,List<Long> labelIds,@jakarta.validation.Valid com.sunshine.yunji.content.article.domain.ArticlePresentation presentation,@Size(max=30) List<@NotBlank @Size(max=100) String> keywordNames,Integer hotDays,String lifespan,Boolean urgent,Boolean pushEnabled,@Size(max=500) String longImageUrl,@Size(max=500) String coverUrl,@Size(max=2000000) String guideLayout){}
    private Timestamp time(Instant t){return t==null?null:Timestamp.from(t);}
    private Map<String,Object> lock(long id,Actors.Staff a){return db.one("SELECT * FROM article WHERE id=? AND tenant_id='000000' AND deleted_at IS NULL FOR UPDATE",id);}
    private List<Long> references(List<Long> ids,String table){
        if(ids==null)return List.of();BusinessException.require(ids.size()<=30&&new HashSet<>(ids).size()==ids.size(),422,"分类或关键词过多/重复");
        for(Long id:ids)db.one("SELECT id FROM "+table+" WHERE id=? AND tenant_id='000000' AND status='ENABLED' AND deleted_at IS NULL",id);
        return List.copyOf(ids);
    }
    public static String normalizedKeyword(String name){return java.text.Normalizer.normalize(Db.text(name,100),java.text.Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);}
    private Map<String,Object> validate(Draft b,Long batch){return validate(b,batch,false);}
    /**
     * @param allowEmptyGuide 允许「还没有正文」的攻略先落库。
     *        攻略（FREE_LAYOUT）的正文只能由自由排版编辑器产出，而编辑器必须先有 articleId 才能写草稿；
     *        新建时又不可能先有正文，否则「新建攻略」这一步永远走不通（见 P1 编辑闭环）。
     *        放行后由 {@link #create} 把条目置为 OFFLINE 并跳过提醒/更替检测，读者端看不到半成品；
     *        编辑器发布（{@link #publishGuideLayout}）时才真正转 PUBLISHED。
     */
    private Map<String,Object> validate(Draft b,Long batch,boolean allowEmptyGuide){
        Db.text(b.title(),255);
        var type=db.one("SELECT * FROM content_type_definition WHERE code=? AND enabled=1",b.contentType());
        BusinessException.require(b.effectiveFrom()==null||b.effectiveTo()==null||b.effectiveTo().isAfter(b.effectiveFrom()),422,"有效期顺序错误");
        BusinessException.require(b.sourceUrl()==null||b.sourceUrl().isBlank()||b.sourceUrl().matches("https?://[^\\s]+"),422,"来源链接仅允许HTTP(S)");
        BusinessException.require(b.coverUrl()==null||b.coverUrl().isBlank()||b.coverUrl().matches("https?://[^\\s<>\"]+"),422,"封面图仅允许HTTP(S)链接");
        String text=Objects.toString(b.richText(),"");
        boolean freeLayout="FREE_LAYOUT".equals(type.get("renderer"));
        boolean emptyGuide=allowEmptyGuide&&freeLayout;
        if(Db.number(type.get("requireBody"))==1)BusinessException.require(emptyGuide
            ||!Jsoup.parse(text).text().isBlank()||!Jsoup.parse(text).select("img[src]").isEmpty()
            ||!(b.guideLayout()==null||b.guideLayout().isBlank())
            ||b.longImageUrl()!=null&&b.longImageUrl().matches("https?://[^\\s<>\"]+"),422,"此类型必须填写二级正文");
        if(Db.number(type.get("requireOriginal"))==1)BusinessException.require(b.originalText()!=null&&!b.originalText().isBlank()||b.sourceUrl()!=null&&!b.sourceUrl().isBlank(),422,"此类型必须填写一级原文或原文链接");
        if(Db.number(type.get("requireSummary"))==1)Db.text(b.summary(),1000);
        if(Db.number(type.get("requireDates"))==1)BusinessException.require(b.effectiveFrom()!=null&&b.effectiveTo()!=null,422,"此类型必须填写起止时间");
        if(Db.number(type.get("requireImage"))==1)BusinessException.require(b.longImageUrl()!=null&&b.longImageUrl().matches("https?://[^\\s<>\"]+"),422,"攻略必须填写HTTP(S)长图链接");
        if(freeLayout)BusinessException.require(emptyGuide||!(b.guideLayout()==null||b.guideLayout().isBlank())||b.longImageUrl()!=null&&b.longImageUrl().matches("https?://[^\\s<>\"]+"),422,"攻略必须提交自由排版文档（或存量长图链接）");
        var categories=references(b.categoryIds(),"content_category");BusinessException.require(categories.size()==1,422,"必须且只能选择一个板块");
        var labels=references(b.labelIds(),"content_label");BusinessException.require(!labels.isEmpty(),422,"至少选择一个板块标签");
        for(long label:labels)BusinessException.require(db.count("SELECT COUNT(*) FROM content_label WHERE id=? AND category_id=?",label,categories.get(0))==1,422,"标签必须属于当前板块");
        var words=new LinkedHashSet<>(references(b.keywordIds(),"keyword"));
        for(String raw:b.keywordNames()==null?List.<String>of():b.keywordNames()){
            String name=Db.text(raw,100),normalized=normalizedKeyword(name);
            BusinessException.require(db.count("SELECT COUNT(*) FROM keyword_blacklist WHERE tenant_id='000000' AND normalized_name=?",normalized)==0,422,"关键词已禁用");
            var aliases=db.rows("SELECT k.id,k.status,k.deleted_at FROM keyword_alias a JOIN keyword k ON k.id=a.keyword_id WHERE a.tenant_id='000000' AND a.normalized_alias=? FOR UPDATE",normalized);
            if(!aliases.isEmpty()){
                var word=aliases.get(0);BusinessException.require("ENABLED".equals(word.get("status"))&&word.get("deletedAt")==null,422,"关键词已停用");words.add(Db.number(word.get("id")));continue;
            }
            db.update("INSERT INTO keyword(id,display_name,normalized_name,import_batch_id) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE normalized_name=VALUES(normalized_name)",db.id(),name,normalized,batch);
            // Authentication can establish an older REPEATABLE READ snapshot before
            // waiting for the content lock. Resolve the upsert using a current read.
            var word=db.one("SELECT id,status,deleted_at FROM keyword WHERE tenant_id='000000' AND normalized_name=? FOR UPDATE",normalized);
            BusinessException.require("ENABLED".equals(word.get("status"))&&word.get("deletedAt")==null,422,"关键词已停用");words.add(Db.number(word.get("id")));
        }
        BusinessException.require(!words.isEmpty()&&words.size()<=30,422,"关键词需1至30个");
        for(long word:words)for(long label:labels)db.update("INSERT IGNORE INTO label_keyword_curation(label_id,keyword_id) VALUES(?,?)",label,word);
        int importance=b.contentWeight()==null?1:b.contentWeight(),hot=b.hotDays()!=null?b.hotDays():b.hotWeight()==null?0:b.hotWeight();
        BusinessException.require(importance>=1&&importance<=5&&hot>=0&&hot<=30,422,"重要度应为1至5，热点天数应为0至30");
        String life=b.lifespan()==null?(b.contentType().equals("NOTICE")?"SCHEDULED":"LONG"):b.lifespan();
        BusinessException.require(Set.of("URGENT","SHORT","LONG","SCHEDULED").contains(life),422,"时限类型错误");
        BusinessException.require(!life.equals("SCHEDULED")||b.effectiveFrom()!=null,422,"定时资讯需要生效时间");
        var rel=new LinkedHashMap<String,Object>();rel.put("categoryIds",categories);rel.put("labelIds",labels);rel.put("keywordIds",List.copyOf(words));
        rel.put("presentation",b.presentation()==null?com.sunshine.yunji.content.article.domain.ArticlePresentation.empty():b.presentation());
        rel.put("importance",importance);rel.put("hotDays",hot);rel.put("lifespan",life);
        rel.put("renderer",type.get("renderer"));return rel;
    }
    @Transactional public Map<String,Object> create(Draft b){return create(b,null,true);}
    @Transactional public Map<String,Object> create(Draft b,Long batch,boolean detect){
        var actor=actors.staff();reminders.lock();db.one("SELECT tenant_id FROM article_replacement_guard WHERE tenant_id='000000' FOR UPDATE");
        // batch==null 才是管理端手点「新建」；批量导入（batch 有值）维持原校验口径，
        // 免得导入的攻略缺图缺正文也被静默建出来、运营以为导入成功了。
        var rel=validate(b,batch,batch==null);long id=db.id(),content=db.id();
        // 攻略新建时允许还没有正文：先建条目（OFFLINE，读者端不可见），再进编辑器排版，发布时上线。
        boolean parked="FREE_LAYOUT".equals(rel.get("renderer"))
            &&(b.guideLayout()==null||b.guideLayout().isBlank())
            &&(b.longImageUrl()==null||b.longImageUrl().isBlank());
        db.update("INSERT INTO article(id,title,content_type,created_by,created_dept_id,import_batch_id,cover_url) VALUES(?,?,?,?,?,?,?)",id,b.title(),b.contentType(),actor.id(),actor.department(),batch,b.coverUrl());
        // One mutable content row, never appended on edits. The FK identity is not a product version.
        db.update("INSERT INTO article_version(id,article_id,version_no,title,relation_snapshot,review_state,cover_url) VALUES(?,?,1,?,?,'APPROVED',?)",content,id,b.title(),db.json(rel),b.coverUrl());
        write(id,content,b,rel,actor,true);
        if(parked){
            // write() 首写默认置 PUBLISHED；半成品不能上架，这里按「下线」处理，等编辑器发布再转上线。
            // 建档不算发布：published_at / hot_until 留空，等编辑器发布时再落，否则发布时间=建档时间、热点从建档日开始消耗。
            db.update("UPDATE article SET status='OFFLINE',published_at=NULL,hot_until=NULL WHERE id=?",id);
            db.event("ARTICLE",id,"ARTICLE_GUIDE_CREATED",Map.of("articleId",Long.toString(id),"contentId",Long.toString(content)));
        }else{
            if(detect)detect(id,null);
            if(b.pushEnabled()==null||b.pushEnabled())reminders.published(id,content,true);
            db.event("ARTICLE",id,"ARTICLE_PUBLISHED",Map.of("articleId",Long.toString(id),"contentId",Long.toString(content)));
        }
        db.audit(actor.id(),"STAFF","ARTICLE_CREATE","ARTICLE",id,Map.of("title",b.title()));return detail(id);
    }
    /**
     * 正文是不是真的空的：没有排版文档，且富文本里既没有文字也没有图片。
     *
     * <p>只判 {@code guide_layout} 会把「存量长图攻略」误判成空（它们 guide_layout 恒为 NULL），
     * 于是编辑时放行、长图被冲掉；用 {@code TRIM(rich_text)<>''} 又会把 {@code <p></p>} 当正文。
     * 两条都踩过，这里统一成「Jsoup 取文字 + 找 img」。</p>
     */
    private boolean emptyBody(Object guideLayout,Object richText){
        if(guideLayout!=null&&!String.valueOf(guideLayout).isBlank())return false;
        String html=Objects.toString(richText,"");
        return Jsoup.parse(html).text().isBlank()&&Jsoup.parse(html).select("img[src]").isEmpty();
    }
    @Transactional public Map<String,Object> edit(long id,Draft b){
        var a=actors.staff();reminders.lock();var row=lock(id,a);
        BusinessException.require(Db.number(row.get("lockVersion"))==b.expectedVersion(),409,"内容已变化，请刷新后重试");
        BusinessException.require(db.count("SELECT COUNT(*) FROM article_replacement WHERE old_article_id=? AND status='RESOLVED'",id)==0,409,"已更替资讯不可编辑，请编辑当前信息");
        long content=Db.number(row.get("currentVersionId"));
        // 只在「已下线 + 正文确实空」时放行：存量长图攻略（guide_layout 为 NULL）不会再被误判成空条目，
        // 编辑时把长图链接清掉会照常 422，而不是静默把正文冲成空、载体降成 TEXT_IMAGE。
        var current=db.one("SELECT guide_layout,rich_text FROM article_version WHERE id=?",content);
        boolean emptyGuide="OFFLINE".equals(row.get("status"))&&emptyBody(current.get("guideLayout"),current.get("richText"));
        var rel=validate(b,null,emptyGuide);write(id,content,b,rel,a,false);
        db.audit(a.id(),"STAFF","ARTICLE_CORRECTION","ARTICLE",id,Map.of("title",b.title()));return detail(id);
    }
    /**
     * 保存草稿（方案 §1.4 saveDraft）：只写草稿区，线上正文/指纹/载体一字不动。
     * 编辑过程中的半成品不会被读者看到；发布时再把草稿提升为正式文档。
     */
    @Transactional public Map<String,Object> saveGuideDraft(long id,String raw,int expectedVersion){
        var a=actors.staff();var row=lock(id,a);
        BusinessException.require(Db.number(row.get("lockVersion"))==expectedVersion,409,"内容已变化，请刷新后重试");
        BusinessException.require(db.count("SELECT COUNT(*) FROM article_replacement WHERE old_article_id=? AND status='RESOLVED'",id)==0,409,"已更替资讯不可编辑，请编辑当前信息");
        String layout=canonicalLayout(raw);
        BusinessException.require(layout!=null,422,"排版文档不能为空");
        long content=Db.number(row.get("currentVersionId"));
        db.update("UPDATE article_version SET guide_layout_draft=?,guide_layout_draft_at=UTC_TIMESTAMP() WHERE id=?",layout,content);
        db.update("UPDATE article SET lock_version=lock_version+1,updated_by=? WHERE id=?",a.id(),id);
        db.audit(a.id(),"STAFF","ARTICLE_GUIDE_DRAFT","ARTICLE",id,Map.of("title",String.valueOf(row.get("title")),"contentDigest",Db.hash(com.sunshine.yunji.content.article.domain.GuideLayoutCanonicalizer.contentOnly(layout))));
        return detail(id);
    }
    /**
     * 发布（方案 §1.4 publish）：校验 → 按标点切句固化 → 编译 StylePlan → 提升为正式文档。
     * 不传 layout 时用已保存的草稿；没有草稿则用当前正式文档重新发布一遍。
     */
    @Transactional public Map<String,Object> publishGuideLayout(long id,String raw,int expectedVersion,String changeSummary){
        var a=actors.staff();var row=lock(id,a);
        BusinessException.require(Db.number(row.get("lockVersion"))==expectedVersion,409,"内容已变化，请刷新后重试");
        BusinessException.require(db.count("SELECT COUNT(*) FROM article_replacement WHERE old_article_id=? AND status='RESOLVED'",id)==0,409,"已更替资讯不可编辑，请编辑当前信息");
        long content=Db.number(row.get("currentVersionId"));
        String source=raw;
        if(source==null||source.isBlank()){
            var v=db.one("SELECT guide_layout_draft,guide_layout FROM article_version WHERE id=?",content);
            source=v.get("guideLayoutDraft")!=null?String.valueOf(v.get("guideLayoutDraft")):Objects.toString(v.get("guideLayout"),"");
        }
        BusinessException.require(!source.isBlank(),422,"没有可发布的排版文档");
        String layout=publishableLayout(source);
        var version=db.one("SELECT relation_snapshot FROM article_version WHERE id=?",content);
        Map<String,Object> rel=version.get("relationSnapshot")==null?Map.of():db.object(String.valueOf(version.get("relationSnapshot")));
        String carrier="FREE_LAYOUT";
        String html=Jsoup.clean(plainFromLayout(layout),Safelist.basicWithImages());
        String stored=com.sunshine.yunji.content.article.domain.GuideLayoutCanonicalizer.withPlan(layout,com.sunshine.yunji.content.article.domain.GuideStyleCompiler.compile(layout));
        String digest=Db.hash(com.sunshine.yunji.content.article.domain.GuideLayoutCanonicalizer.contentOnly(layout));
        db.update("UPDATE article_version SET guide_layout=?,guide_layout_draft=NULL,guide_layout_draft_at=NULL,rich_text=?,carrier_type=?,content_digest=?,governance_digest=? WHERE id=?",
            stored,html,carrier,digest,Db.hash(carrier+"|"+row.get("title")+"|"+rel.get("categoryIds")+"|"+rel.get("labelIds")),content);
        // 新建条目阶段 published_at 被清成 NULL（建档不等于发布），这里补上：
        // published_at 取 COALESCE（已发布过的不改），hot_until 只在第一次有值，重发不续期热点。
        int hotWeight=(int)Db.number(row.get("hotWeight"));
        var bizToday=LocalDate.now(com.sunshine.yunji.content.discovery.domain.FeedRanking.BUSINESS_ZONE);
        java.sql.Date firstHot=java.sql.Date.valueOf(bizToday.plusDays(Math.max(hotWeight,0)));
        db.update("UPDATE article SET carrier_type=?,status='PUBLISHED',published_at=COALESCE(published_at,UTC_TIMESTAMP()),hot_until=IF(hot_weight>0,COALESCE(hot_until,?),hot_until),lock_version=lock_version+1,updated_by=? WHERE id=?",carrier,firstHot,a.id(),id);
        // 注意：这里不能调 reminders.published(id,content,false)。
        // capture() 的幂等键是 (user_id, article_id, version_id)，而本项目 content 行是
        // 「一条可变行、编辑不追加版本」，version_id 恒定 → INSERT IGNORE 一定被吞，
        // 调了也不产生任何变更记录，属于假接线。真要支持「攻略更新提醒」，
        // 得改 capture 的幂等语义（影响强提醒全链路），不在排版这条线里顺手改。
        db.audit(a.id(),"STAFF","ARTICLE_GUIDE_PUBLISH","ARTICLE",id,Map.of("title",String.valueOf(row.get("title")),"contentDigest",digest,"changeSummary",Objects.toString(changeSummary,""),"planVersion",String.valueOf(com.sunshine.yunji.content.article.domain.GuideStyleCompiler.currentPlanVersion())));
        db.event("ARTICLE",id,"ARTICLE_PUBLISHED",Map.of("articleId",Long.toString(id),"contentId",Long.toString(content)));
        return detail(id);
    }
    @SuppressWarnings("unchecked") private void write(long id,long content,Draft b,Map<String,Object> rel,Actors.Staff a,boolean first){
        String layout=publishableLayout(b.guideLayout());
        boolean legacyImage=b.longImageUrl()!=null&&!b.longImageUrl().isBlank();
        String carrier=layout!=null?"FREE_LAYOUT":(legacyImage?"LONG_IMAGE":"TEXT_IMAGE");
        String html=Objects.toString(b.richText(),"");
        if(layout!=null)html=plainFromLayout(layout);
        else if(legacyImage)html="<img src=\""+org.jsoup.nodes.Entities.escape(b.longImageUrl())+"\" />";
        html=Jsoup.clean(html,Safelist.basicWithImages());
        db.update("UPDATE article_version SET title=?,summary=?,rich_text=?,source_name=?,source_url=?,content_type=?,effective_from=?,effective_to=?,relation_snapshot=?,original_text=?,interpretation=NULL,carrier_type=?,pinned=?,content_weight=?,hot_weight=?,guide_layout=?,content_digest=?,governance_digest=? WHERE id=?",b.title(),b.summary(),html,b.sourceName(),legacyImage?null:b.sourceUrl(),b.contentType(),time(b.effectiveFrom()),time(b.effectiveTo()),db.json(rel),legacyImage?null:b.originalText(),carrier,b.pinned()!=null&&b.pinned(),rel.get("importance"),rel.get("hotDays"),layout==null?null:com.sunshine.yunji.content.article.domain.GuideLayoutCanonicalizer.withPlan(layout,com.sunshine.yunji.content.article.domain.GuideStyleCompiler.compile(layout)),layout==null?null:Db.hash(com.sunshine.yunji.content.article.domain.GuideLayoutCanonicalizer.contentOnly(layout)),layout==null?null:Db.hash(carrier+"|"+b.title()+"|"+rel.get("categoryIds")+"|"+rel.get("labelIds")),content);
        String taxonomy=Db.hash(rel.get("categoryIds")+"|"+new TreeSet<>((List<Long>)rel.get("labelIds"))+"|"+new TreeSet<>((List<Long>)rel.get("keywordIds")));
        var today=LocalDate.now(com.sunshine.yunji.content.discovery.domain.FeedRanking.BUSINESS_ZONE);int hot=((Number)rel.get("hotDays")).intValue();
        // TODO: 待确认（URGENT 时限是否应自动置 urgent）
        db.update("UPDATE article SET title=?,summary=?,source_name=?,source_url=?,content_type=?,effective_from=?,effective_to=?,pinned=?,content_weight=?,hot_weight=?,hot_until=?,hot_archived_at=NULL,lifespan=?,urgent=?,push_enabled=?,taxonomy_hash=?,carrier_type=?,status=IF(?,'PUBLISHED',status),current_version_id=?,latest_version_id=?,version_no=1,submitted_version_id=NULL,published_at=COALESCE(published_at,UTC_TIMESTAMP()),lock_version=lock_version+1,updated_by=?,cover_url=? WHERE id=?",b.title(),b.summary(),b.sourceName(),legacyImage?null:b.sourceUrl(),b.contentType(),time(b.effectiveFrom()),time(b.effectiveTo()),b.pinned()!=null&&b.pinned(),rel.get("importance"),hot,hotUntil(id,first,hot,today),rel.get("lifespan"),b.urgent()!=null&&b.urgent()||"URGENT".equals(rel.get("lifespan")),b.pushEnabled()==null||b.pushEnabled(),taxonomy,carrier,first,content,content,a.id(),b.coverUrl(),id);
        for(var pair:List.of(new String[]{"categoryIds","article_category_rel","category_id"},new String[]{"labelIds","article_label_rel","label_id"},new String[]{"keywordIds","article_keyword_rel","keyword_id"})){
            db.update("DELETE FROM "+pair[1]+" WHERE article_id=?",id);for(long value:(List<Long>)rel.get(pair[0]))db.update("INSERT INTO "+pair[1]+"(article_id,"+pair[2]+") VALUES(?,?)",id,value);
        }
    }
    private java.sql.Date hotUntil(long id,boolean first,int days,LocalDate today){
        if(days==0)return null;
        if(!first){var old=db.one("SELECT hot_weight,hot_until FROM article WHERE id=?",id);if(Db.number(old.get("hotWeight"))==days&&old.get("hotUntil")!=null)return java.sql.Date.valueOf(old.get("hotUntil").toString());}
        return java.sql.Date.valueOf(today.plusDays(days));
    }
    @Transactional public void detect(long id,Long batch){
        String extra=batch==null?" AND old.created_at<newer.created_at ":" AND (old.import_batch_id IS NULL OR old.import_batch_id<>?) AND old.created_at<(SELECT created_at FROM article_import_batch WHERE id=?) ";
        var args=new ArrayList<Object>();args.add(id);if(batch!=null){args.add(batch);args.add(batch);}
        var olds=db.rows("SELECT old.id FROM article old JOIN article newer ON newer.id=? AND newer.taxonomy_hash=old.taxonomy_hash WHERE old.id<>newer.id AND old.status='PUBLISHED' AND old.deleted_at IS NULL AND (old.effective_to IS NULL OR old.effective_to>UTC_TIMESTAMP()) "+extra,args.toArray());
        for(var old:olds)db.update("INSERT IGNORE INTO article_replacement_candidate(id,old_article_id,new_article_id) VALUES(?,?,?)",db.id(),old.get("id"),id);
    }
    /**
     * 每条信息当前有效的强提醒人数（target_type='ARTICLE' 且 enabled=1）。
     * 返回 Map<文章ID, 人数>，只用于管理端展示。
     */
    public java.util.Map<Long,Long> reminderCounts() {
        actors.staff();
        var out = new java.util.LinkedHashMap<Long,Long>();
        for (var row : db.rows("SELECT rt.target_id,COUNT(*) AS c FROM reminder_tracking rt JOIN app_user u ON u.id=rt.user_id AND u.status='ACTIVE' WHERE rt.target_type='ARTICLE' AND rt.enabled=1 GROUP BY rt.target_id")) {
            out.put(Long.parseLong(String.valueOf(row.get("targetId"))), ((Number)row.get("c")).longValue());
        }
        return out;
    }
    public List<Map<String,Object>> list(){actors.staff();return db.rows("SELECT * FROM article WHERE tenant_id='000000' AND deleted_at IS NULL ORDER BY updated_at DESC,id DESC LIMIT 200");}
    public Map<String,Object> page(int page,int size,String query){
        actors.staff();String term="%"+query.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
        String where="tenant_id='000000' AND deleted_at IS NULL AND title LIKE ? ESCAPE '!'";
        return Map.of("items",db.rows(REPLACEMENT_TAIL+"SELECT a.*,rt.tail AS replaced_by_article_id FROM article a LEFT JOIN replacement_tail rt ON rt.root=a.id AND rt.rn=1 WHERE "+where+" ORDER BY a.updated_at DESC,a.id DESC LIMIT ? OFFSET ?",term,size,(page-1)*size),"total",db.count("SELECT COUNT(*) FROM article WHERE "+where,term),"page",page,"size",size);
    }
    public Map<String,Object> detail(long id){actors.staff();var row=db.one("SELECT a.*,v.rich_text,v.original_text,v.relation_snapshot,v.guide_layout,v.guide_layout_draft FROM article a LEFT JOIN article_version v ON v.id=a.current_version_id WHERE a.id=? AND a.tenant_id='000000' AND a.deleted_at IS NULL",id);return row;}
    @Transactional public Map<String,Object> state(long id,int expected,String action){
        var actor=actors.staff();reminders.lock();var row=lock(id,actor);BusinessException.require(Db.number(row.get("lockVersion"))==expected,409,"内容已变化，请刷新");
        BusinessException.require(Set.of("OFFLINE","RESTORE","DELETE","END").contains(action),422,"未知操作");
        if(action.equals("RESTORE")){
            BusinessException.require(db.count("SELECT COUNT(*) FROM article_replacement WHERE old_article_id=? AND status='RESOLVED'",id)==0,409,"已更替资讯不可恢复主动展示");
            // 「新建攻略」会先落一条 OFFLINE 的半成品，列表上直接点「恢复」等于把空正文上架；
            // 没排版正文的攻略只能从编辑器发布，不给这条后门。
            // 判空口径必须和 validate 一致：SQL 里 TRIM(rich_text)<>'' 会把 <p></p> 当成有正文，
            // 而 JSON 列与 '' 比较实际只等价于「非 NULL」。所以取回字段交给 emptyBody 判。
            // 只对「此类型必须有正文」的资讯生效：require_body=0 的类型（将来可能有）空正文是合法的，不该被 409 挡住。
            var content=db.one("SELECT d.require_body,v.guide_layout,v.rich_text FROM article a JOIN content_type_definition d ON d.code=a.content_type LEFT JOIN article_version v ON v.id=a.current_version_id WHERE a.id=?",id);
            if(Db.number(content.get("requireBody"))==1)
                BusinessException.require(!emptyBody(content.get("guideLayout"),content.get("richText")),409,"这条资讯还没有正文，补齐后再恢复展示（攻略请进编辑器排版并发布）");
        }
        if(action.equals("END"))db.update("UPDATE article SET effective_from=IF(effective_from>=UTC_TIMESTAMP(),NULL,effective_from),effective_to=UTC_TIMESTAMP(),lock_version=lock_version+1 WHERE id=?",id);
        else if(action.equals("DELETE"))db.update("UPDATE article SET deleted_at=UTC_TIMESTAMP(),lock_version=lock_version+1 WHERE id=?",id);
        else db.update("UPDATE article SET status=?,lock_version=lock_version+1 WHERE id=?",action.equals("OFFLINE")?"OFFLINE":"PUBLISHED",id);
        if(!action.equals("RESTORE"))db.update("UPDATE reminder_change SET state='CANCELLED' WHERE article_id=? AND state='PENDING'",id);
        db.audit(actor.id(),"STAFF","ARTICLE_"+action,"ARTICLE",id,Map.of());return Map.of("id",Long.toString(id),"action",action);
    }
    public List<Map<String,Object>> candidates(){actors.staff();return db.rows("SELECT c.*,old.title old_title,newer.title new_title FROM article_replacement_candidate c JOIN article old ON old.id=c.old_article_id JOIN article newer ON newer.id=c.new_article_id WHERE c.status='PENDING' AND old.deleted_at IS NULL AND newer.deleted_at IS NULL ORDER BY c.created_at,c.id LIMIT 500");}
    @Transactional public void ignore(long id){var a=actors.staff();db.update("UPDATE article_replacement_candidate SET status='IGNORED',resolved_by=?,resolved_at=UTC_TIMESTAMP() WHERE id=? AND status='PENDING'",a.id(),id);db.audit(a.id(),"STAFF","REPLACEMENT_IGNORE","CANDIDATE",id,Map.of());}
    private void migrateSubscriptions(long old,long newer,Actors.Staff actor){
        var users=new HashSet<Long>();
        for(var f:db.rows("SELECT * FROM user_follow WHERE target_type='ARTICLE' AND target_id=? AND deleted_at IS NULL ORDER BY user_id FOR UPDATE",old)){
            long user=Db.number(f.get("userId")),oldFollow=Db.number(f.get("id"));users.add(user);
            db.update("INSERT INTO user_follow(id,user_id,target_type,target_id) VALUES(?,?,'ARTICLE',?) ON DUPLICATE KEY UPDATE deleted_at=NULL",db.id(),user,newer);
            var target=db.one("SELECT id FROM user_follow WHERE user_id=? AND target_type='ARTICLE' AND target_id=? FOR UPDATE",user,newer);
            var preferences=db.rows("SELECT * FROM subscription_box_preference WHERE user_id=? AND follow_id=?",user,oldFollow);
            if(!preferences.isEmpty()){
                var pref=preferences.get(0);
                // An explicitly configured target preference wins over an inherited old one.
                db.update("INSERT IGNORE INTO subscription_box_preference(user_id,follow_id,hidden,push_enabled) VALUES(?,?,?,?)",user,target.get("id"),pref.get("hidden"),pref.get("pushEnabled"));
            }
            db.update("UPDATE user_follow SET deleted_at=UTC_TIMESTAMP() WHERE id=?",oldFollow);
        }
        // Reminders are independent of follows. Migrate paused rules as well as active ones.
        for(var rule:db.rows("SELECT * FROM notification_rule WHERE target_type='ARTICLE' AND target_id=? ORDER BY user_id,id FOR UPDATE",old)){
            long user=Db.number(rule.get("userId"));users.add(user);
            String hash=com.sunshine.yunji.content.notification.application.NotificationService.ruleHash(db,"ARTICLE",newer,rule.get("mode").toString(),rule.get("channel").toString(),rule.get("timezone").toString(),Objects.toString(rule.get("scheduledAt"),""),Objects.toString(rule.get("localSendTime"),""));
            var duplicates=db.rows("SELECT id FROM notification_rule WHERE user_id=? AND rule_hash=? AND id<>? FOR UPDATE",user,hash,rule.get("id"));
            // Preserve the explicit target rule; obsolete rule becomes a disabled historical copy.
            if(duplicates.isEmpty())db.update("UPDATE notification_rule SET target_id=?,rule_hash=?,lock_version=lock_version+1 WHERE id=?",newer,hash,rule.get("id"));
            else db.update("UPDATE notification_rule SET target_id=?,rule_hash=?,enabled=0,next_run_at=NULL,lock_version=lock_version+1 WHERE id=?",newer,Db.hash("REPLACED_DUPLICATE:"+rule.get("id")),rule.get("id"));
        }
        for(long user:users){
            db.update("UPDATE user_replacement_notice SET new_article_id=? WHERE user_id=? AND new_article_id=?",newer,user,old);
            db.update("INSERT INTO user_replacement_notice(user_id,follow_id,old_article_id,new_article_id) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE new_article_id=VALUES(new_article_id)",user,db.id(),old,newer);
            db.audit(actor.id(),"STAFF","REPLACEMENT_SUBSCRIPTIONS_MIGRATED","ARTICLE",old,Map.of("userId",Long.toString(user),"targetId",Long.toString(newer)));
        }
    }
    @Transactional public Map<String,Object> replace(long old,long newer){
        var a=actors.staff();BusinessException.require(old!=newer,422,"不能替换自身");
        reminders.lock();db.one("SELECT tenant_id FROM article_replacement_guard WHERE tenant_id='000000' FOR UPDATE");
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
        migrateSubscriptions(old,newer,a);
        reminders.replaced(old,newer,Db.number(db.one("SELECT current_version_id FROM article WHERE id=?",newer).get("currentVersionId")));
        db.update("UPDATE article SET effective_from=IF(effective_from>=UTC_TIMESTAMP(),NULL,effective_from),effective_to=UTC_TIMESTAMP(),lock_version=lock_version+1 WHERE id=?",old);
        db.update("UPDATE article_replacement_candidate SET status=IF(new_article_id=?,'CONFIRMED','OBSOLETE'),resolved_by=?,resolved_at=UTC_TIMESTAMP() WHERE old_article_id=? AND status='PENDING'",newer,a.id(),old);
        db.audit(a.id(),"STAFF","REPLACE","ARTICLE",old,Map.of("newArticleId",Long.toString(newer)));return Map.of("oldArticleId",Long.toString(old),"newArticleId",Long.toString(newer));
    }
}
