package com.sunshine.yunji.content.subscription.application;
import com.sunshine.yunji.content.shared.*;
import com.sunshine.yunji.content.article.application.ArticleAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
@Service
public class SubscriptionService {
 private final Db db;private final ArticleAccess articles;
 public SubscriptionService(Db db,ArticleAccess articles){this.db=db;this.articles=articles;}
 @Transactional public void acceptReplacement(long user,long old,long target){
  db.one("SELECT tenant_id FROM article_replacement_guard WHERE tenant_id='000000' FOR UPDATE");
  var view=articles.replacement(old);
  BusinessException.require(view.target()!=null&&view.target().id().equals(Long.toString(target)),409,"替换目标已变化或不可见，请重新查看");
  var follow=db.one("SELECT id FROM user_follow WHERE user_id=? AND target_type='ARTICLE' AND target_id=? AND deleted_at IS NULL FOR UPDATE",user,old);
  follow(user,"ARTICLE",target,true);db.update("UPDATE user_follow SET deleted_at=UTC_TIMESTAMP() WHERE id=?",follow.get("id"));
  db.audit(user,"CUSTOMER","FOLLOW_REPLACEMENT_ACCEPT","ARTICLE",old,Map.of("targetId",Long.toString(target)));
 }
 @Transactional public void follow(long user,String type,long id,boolean enabled){
  BusinessException.require(Set.of("KEYWORD","ARTICLE").contains(type),422,"订阅类型不支持");
  if(enabled){if(type.equals("ARTICLE"))articles.visible(id);else db.one("SELECT id FROM keyword WHERE id=? AND status='ENABLED' AND tenant_id='000000' AND deleted_at IS NULL",id);
   db.update("INSERT INTO user_follow(id,user_id,target_type,target_id) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE deleted_at=NULL",db.id(),user,type,id);
  }else db.update("UPDATE user_follow SET deleted_at=UTC_TIMESTAMP() WHERE user_id=? AND target_type=? AND target_id=?",user,type,id);
  db.audit(user,"CUSTOMER","FOLLOW_SET",type,id,Map.of("enabled",enabled));
 }
 public List<Map<String,Object>> follows(long user){return db.rows("SELECT f.*,COALESCE(k.display_name,a.title) name,COALESCE(p.hidden,0) hidden FROM user_follow f LEFT JOIN keyword k ON f.target_type='KEYWORD' AND k.id=f.target_id LEFT JOIN article a ON f.target_type='ARTICLE' AND a.id=f.target_id LEFT JOIN subscription_box_preference p ON p.follow_id=f.id AND p.user_id=f.user_id WHERE f.user_id=? AND f.deleted_at IS NULL ORDER BY f.created_at DESC,f.id DESC LIMIT 200",user);}
 @Transactional public void hide(long user,long follow,boolean hidden){db.one("SELECT id FROM user_follow WHERE id=? AND user_id=? AND deleted_at IS NULL",follow,user);db.update("INSERT INTO subscription_box_preference(user_id,follow_id,hidden) VALUES(?,?,?) ON DUPLICATE KEY UPDATE hidden=VALUES(hidden)",user,follow,hidden);db.audit(user,"CUSTOMER","SUBSCRIPTION_HIDE","FOLLOW",follow,Map.of("hidden",hidden));}
 public List<Map<String,Object>> boxes(long user){var rows=follows(user);for(var f:rows){var items=db.rows("SELECT a.id,a.title,a.current_version_id,IF(r.read_version_id=a.current_version_id,0,1) unread FROM article a LEFT JOIN user_read_state r ON r.article_id=a.id AND r.user_id=? WHERE "+ArticleAccess.VISIBLE+" AND (?='ARTICLE' AND a.id=? OR ?='KEYWORD' AND EXISTS(SELECT 1 FROM article_keyword_rel k WHERE k.article_id=a.id AND k.keyword_id=?)) ORDER BY a.published_at DESC,a.id DESC LIMIT 100",user,f.get("targetType"),f.get("targetId"),f.get("targetType"),f.get("targetId"));f.put("items",items);f.put("unreadCount",items.stream().filter(i->Db.number(i.get("unread"))==1).count());if("ARTICLE".equals(f.get("targetType"))){try{f.put("replacement",articles.replacement(Db.number(f.get("targetId"))));}catch(BusinessException e){if(e.status!=404)throw e;}}}return rows;}
}
