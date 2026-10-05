package com.sunshine.yunji.content.article.infrastructure;

import com.sunshine.yunji.content.article.domain.*;
import com.sunshine.yunji.content.shared.BusinessException;
import com.sunshine.yunji.content.shared.Db;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Repository
public class JdbcArticleRepository implements ArticleRepository {
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private static final String VISIBLE = " a.tenant_id=:tenant AND a.deleted_at IS NULL AND a.status='PUBLISHED' AND a.visibility='PUBLIC' AND a.published_at <= UTC_TIMESTAMP() AND (a.effective_from IS NULL OR a.effective_from<=UTC_TIMESTAMP()) AND (a.effective_to IS NULL OR a.effective_to>UTC_TIMESTAMP()) AND a.current_version_id IS NOT NULL ";
    private static final RowMapper<ArticleCard> CARD = (r,i) -> card(r);
    public JdbcArticleRepository(NamedParameterJdbcTemplate jdbc,ObjectMapper mapper) { this.jdbc=jdbc;this.mapper=mapper; }
    private static Instant time(ResultSet r,String name) throws SQLException {
        Timestamp t=r.getTimestamp(name, Calendar.getInstance(TimeZone.getTimeZone("UTC")));
        return t==null?null:t.toInstant();
    }
    private static ArticleCard card(ResultSet r) throws SQLException {
        return new ArticleCard(r.getString("id"),r.getString("title"),r.getString("summary"),r.getString("cover_url"),r.getString("content_type"),r.getString("source_name"),time(r,"published_at"),time(r,"effective_to"),r.getInt("score"));
    }
    private String where(MapSqlParameterSource p,String q,Long categoryId,Long organizationId) {
        String where=VISIBLE;
        if(q!=null&&!q.isBlank()) {
            where+=" AND (a.title LIKE :q ESCAPE '!' OR a.summary LIKE :q ESCAPE '!' OR a.source_name LIKE :q ESCAPE '!')";
            p.addValue("q","%"+q.replace("!","!!").replace("%","!%").replace("_","!_")+"%");
        }
        if(categoryId!=null) {
            where+=" AND EXISTS (SELECT 1 FROM article_category_rel r JOIN content_category c ON c.id=r.category_id WHERE r.article_id=a.id AND r.category_id=:category AND c.tenant_id=:tenant AND c.deleted_at IS NULL AND c.status='ENABLED')";
            p.addValue("category",categoryId);
        }
        if(organizationId!=null) {
            where+=" AND EXISTS (SELECT 1 FROM article_organization_rel r JOIN organization o ON o.id=r.organization_id WHERE r.article_id=a.id AND r.organization_id=:organization AND o.tenant_id=:tenant AND o.deleted_at IS NULL AND o.status='ENABLED')";
            p.addValue("organization",organizationId);
        }
        return where;
    }
    @Override @Transactional public ArticlePage page(String tenantId,int pageNum,int pageSize,String q,Long categoryId,Long organizationId,String cursor,String snapshotAt) {
        var p=new MapSqlParameterSource("tenant",tenantId);
        String fingerprint=Db.hash(tenantId+"|"+Objects.toString(q,"")+"|"+categoryId+"|"+organizationId+"|"+pageSize);
        List<ArticleCard> frozen;
        String token; Instant issued; int offset=(pageNum-1)*pageSize;
        try {
            if(cursor==null||cursor.isBlank()) {
                BusinessException.require(snapshotAt==null||snapshotAt.isBlank(),400,"重新查询请清除旧快照");
                frozen=jdbc.query("SELECT a.*,0 score FROM article a WHERE "+where(p,q,categoryId,organizationId)+" ORDER BY a.published_at DESC,a.id DESC LIMIT 10001",p,CARD);
                BusinessException.require(frozen.size()<=10000,422,"结果超过10000条，请按分类或组织缩小查询");
                token=UUID.randomUUID().toString(); issued=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
                p.addValue("token",Db.hash(token)).addValue("fingerprint",fingerprint).addValue("issued",Timestamp.from(issued))
                    .addValue("cards",mapper.writeValueAsString(frozen));
                jdbc.update("DELETE FROM article_feed_snapshot WHERE expires_at<UTC_TIMESTAMP() LIMIT 100",p);
                jdbc.update("INSERT INTO article_feed_snapshot(token_hash,tenant_id,query_hash,issued_at,expires_at,cards_json) VALUES(:token,:tenant,:fingerprint,:issued,UTC_TIMESTAMP()+INTERVAL 10 MINUTE,:cards)",p);
            } else {
                String[] parts=cursor.split(":",-1);
                BusinessException.require(parts.length==2&&parts[0].matches("[a-f0-9-]{36}")&&parts[1].matches("[0-9]{1,6}"),400,"cursor 无效");
                token=parts[0];offset=Integer.parseInt(parts[1]);p.addValue("token",Db.hash(token));
                var found=jdbc.queryForList("SELECT *,DATE_FORMAT(issued_at,'%Y-%m-%dT%H:%i:%s.%fZ') issued_iso FROM article_feed_snapshot WHERE token_hash=:token AND tenant_id=:tenant AND expires_at>UTC_TIMESTAMP()",p);
                BusinessException.require(!found.isEmpty(),409,"资讯快照已过期，请刷新列表");
                var row=found.get(0);BusinessException.require(fingerprint.equals(row.get("query_hash")),400,"cursor 与查询条件不匹配");
                issued=Instant.parse(row.get("issued_iso").toString());
                BusinessException.require(snapshotAt!=null&&issued.equals(Instant.parse(snapshotAt)),400,"快照标识不匹配");
                frozen=mapper.readValue(row.get("cards_json").toString(),new TypeReference<List<ArticleCard>>(){});
            }
        } catch(BusinessException e) { throw e; }
        catch(Exception e) { throw new BusinessException(400,"资讯快照或cursor 无效"); }
        BusinessException.require(offset>=0&&offset<=frozen.size(),400,"cursor 越界");
        // Membership/order survives new publications. Current visibility is rechecked so
        // revoked content never leaks through an earlier public snapshot.
        Set<String> visible=new HashSet<>();
        if(!frozen.isEmpty()) {
            p.addValue("ids",frozen.stream().map(ArticleCard::id).toList());
            visible.addAll(jdbc.query("SELECT a.id FROM article a WHERE "+where(p,q,categoryId,organizationId)+" AND a.id IN (:ids)",p,(r,i)->r.getString(1)));
        }
        List<ArticleCard> items=new ArrayList<>();int next=offset;
        while(next<frozen.size()&&items.size()<pageSize) { ArticleCard item=frozen.get(next++);if(visible.contains(item.id()))items.add(item); }
        boolean hasMore=frozen.subList(next,frozen.size()).stream().anyMatch(c->visible.contains(c.id()));
        return new ArticlePage(items,visible.size(),pageNum,pageSize,issued.toString(),hasMore?token+":"+next:null);
    }
    @Override public Optional<ArticleDetail> detail(String tenantId,long id) {
        var p=new MapSqlParameterSource("tenant",tenantId).addValue("id",id);
        List<ArticleDetail> rows=jdbc.query("SELECT a.*,0 score,v.rich_text FROM article a JOIN article_version v ON v.id=a.current_version_id AND v.article_id=a.id WHERE "+VISIBLE+" AND a.id=:id",p,(r,i)->new ArticleDetail(card(r),r.getString("rich_text"),r.getString("source_url"),r.getString("current_version_id")));
        return rows.stream().findFirst();
    }
}
