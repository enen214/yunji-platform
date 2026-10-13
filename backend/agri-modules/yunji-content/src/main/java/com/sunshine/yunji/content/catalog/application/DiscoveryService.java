package com.sunshine.yunji.content.catalog.application;

import com.sunshine.yunji.content.shared.*;
import com.sunshine.yunji.content.article.application.ArticleAccess;
import com.sunshine.yunji.content.identity.application.Actors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class DiscoveryService {
    private final Db db; private final Actors actors;
    public DiscoveryService(Db db,Actors actors){this.db=db;this.actors=actors;}
    public List<Map<String,Object>> boards(){return db.rows("SELECT c.id,c.parent_id,c.name,c.description,(SELECT COUNT(*) FROM article_category_rel r JOIN article a ON a.id=r.article_id WHERE r.category_id=c.id AND "+ArticleAccess.VISIBLE+") article_count FROM content_category c WHERE c.tenant_id='000000' AND c.status='ENABLED' AND c.deleted_at IS NULL ORDER BY c.sort_order,c.id LIMIT 500");}
    public List<Map<String,Object>> keywords(long label){return db.rows("SELECT DISTINCT k.id,k.display_name name FROM keyword k JOIN article_keyword_rel kr ON kr.keyword_id=k.id JOIN article_label_rel lr ON lr.article_id=kr.article_id JOIN content_label l ON l.id=lr.label_id JOIN content_category c ON c.id=l.category_id JOIN article a ON a.id=kr.article_id WHERE l.id=? AND l.status='ENABLED' AND l.deleted_at IS NULL AND c.status='ENABLED' AND c.deleted_at IS NULL AND k.status='ENABLED' AND k.deleted_at IS NULL AND k.tenant_id='000000' AND "+ArticleAccess.VISIBLE+" ORDER BY k.display_name,k.id LIMIT 100",label);}
    public List<Map<String,Object>> history(long user){return db.rows("SELECT query,searched_at FROM customer_search_history WHERE user_id=? ORDER BY searched_at DESC,query LIMIT 20",user);}
    @Transactional public void remember(long user,String query){
        db.one("SELECT id FROM app_user WHERE id=? FOR UPDATE",user);
        db.update("INSERT INTO customer_search_history(user_id,query) VALUES(?,?) ON DUPLICATE KEY UPDATE searched_at=UTC_TIMESTAMP()",user,Db.text(query,100));
        var rows=db.rows("SELECT query FROM customer_search_history WHERE user_id=? ORDER BY searched_at DESC,query LIMIT 20,100",user);
        for(var row:rows)db.update("DELETE FROM customer_search_history WHERE user_id=? AND query=?",user,row.get("query"));
    }
    @Transactional public void clear(long user){db.update("DELETE FROM customer_search_history WHERE user_id=?",user);db.audit(user,"CUSTOMER","SEARCH_HISTORY_CLEAR","USER",user,Map.of());}
    // Only published, managed keywords may appear publicly. Arbitrary private queries never become hot terms.
    public List<Map<String,Object>> hot(){return db.rows("SELECT k.id,k.display_name name,COUNT(DISTINCT h.user_id) searchers FROM keyword k JOIN customer_search_history h ON h.query=k.display_name JOIN app_user u ON u.id=h.user_id AND u.status='ACTIVE' AND u.deleted_at IS NULL WHERE h.searched_at>=UTC_TIMESTAMP()-INTERVAL 7 DAY AND k.tenant_id='000000' AND k.status='ENABLED' AND k.deleted_at IS NULL AND EXISTS(SELECT 1 FROM article_keyword_rel r JOIN article a ON a.id=r.article_id WHERE r.keyword_id=k.id AND "+ArticleAccess.VISIBLE+") GROUP BY k.id,k.display_name HAVING COUNT(DISTINCT h.user_id)>=3 ORDER BY searchers DESC,k.id LIMIT 10");}
    public Map<String,Object> summary(long user){
        long unread=db.count("SELECT COUNT(*) FROM article a LEFT JOIN user_read_state r ON r.article_id=a.id AND r.user_id=? WHERE "+ArticleAccess.CURRENT+" AND (r.read_version_id IS NULL OR r.read_version_id<>a.current_version_id) AND EXISTS(SELECT 1 FROM user_follow f LEFT JOIN subscription_box_preference p ON p.follow_id=f.id AND p.user_id=f.user_id WHERE f.user_id=? AND f.deleted_at IS NULL AND COALESCE(p.hidden,0)=0 AND COALESCE(p.push_enabled,1)=1 AND ((f.target_type='ARTICLE' AND f.target_id=a.id) OR (f.target_type='CATEGORY' AND EXISTS(SELECT 1 FROM article_category_rel x WHERE x.article_id=a.id AND x.category_id=f.target_id)) OR (f.target_type='KEYWORD' AND EXISTS(SELECT 1 FROM article_keyword_rel x WHERE x.article_id=a.id AND x.keyword_id=f.target_id)) OR (f.target_type='LABEL' AND EXISTS(SELECT 1 FROM article_label_rel x JOIN content_label l ON l.id=x.label_id WHERE x.article_id=a.id AND x.label_id=f.target_id AND l.status='ENABLED' AND l.deleted_at IS NULL))))",user,user);
        long sent=db.count("SELECT COUNT(*) FROM notification_delivery WHERE user_id=? AND status='SENT' AND sent_at>=DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR)-INTERVAL 8 HOUR",user);
        return Map.of("unreadCount",unread,"sentToday",sent,"timezone","Asia/Shanghai");
    }
    @Transactional public void favorite(long user,long activity,boolean enabled){
        if(enabled){db.one("SELECT id FROM activity WHERE id=? AND tenant_id='000000' AND status='PUBLISHED'",activity);db.update("INSERT IGNORE INTO activity_favorite(user_id,activity_id) VALUES(?,?)",user,activity);}
        else db.update("DELETE FROM activity_favorite WHERE user_id=? AND activity_id=?",user,activity);
        db.audit(user,"CUSTOMER","ACTIVITY_FAVORITE","ACTIVITY",activity,Map.of("enabled",enabled));
    }
    public List<Map<String,Object>> favorites(long user){return db.rows("SELECT a.id,a.title,a.event_start,a.event_end FROM activity_favorite f JOIN activity a ON a.id=f.activity_id WHERE f.user_id=? AND a.tenant_id='000000' AND a.status='PUBLISHED' ORDER BY f.created_at DESC,a.id LIMIT 200",user);}
    public Map<String,Object> customers(int page,int size,String q){
        var staff=actors.staff();BusinessException.require(staff.admin(),403,"客户目录仅开放给超级管理员");
        String term="%"+q.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
        String where="tenant_id='000000' AND deleted_at IS NULL AND COALESCE(nickname,'') LIKE ? ESCAPE '!'";
        return Map.of("total",db.count("SELECT COUNT(*) FROM app_user WHERE "+where,term),"items",db.rows("SELECT id,nickname,organization_id,status,created_at,last_login_at FROM app_user WHERE "+where+" ORDER BY created_at DESC,id LIMIT ? OFFSET ?",term,size,(page-1)*size));
    }
}
