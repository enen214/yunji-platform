package com.sunshine.yunji.content.subscription.application;
import com.sunshine.yunji.content.shared.*;
import com.sunshine.yunji.content.article.application.ArticleAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
@Service
public class SubscriptionService {
 private final Db db;private final ArticleAccess articles;private final com.sunshine.yunji.content.notification.application.ReminderTrackingService reminders;
 @Transactional public void followLabels(long user,List<Long> ids,boolean enabled){for(long id:new TreeSet<>(ids))follow(user,"LABEL",id,enabled);}
 public SubscriptionService(Db db,ArticleAccess articles,com.sunshine.yunji.content.notification.application.ReminderTrackingService reminders){this.db=db;this.articles=articles;this.reminders=reminders;}
 @Transactional public void acceptReplacement(long user,long old,long target){
  reminders.lock();db.one("SELECT tenant_id FROM article_replacement_guard WHERE tenant_id='000000' FOR UPDATE");
  var view=articles.replacement(old);
  BusinessException.require(view.target()!=null&&view.target().id().equals(Long.toString(target)),409,"替换目标已变化或不可见，请重新查看");
  var migrated=db.rows("SELECT follow_id,new_article_id FROM user_replacement_notice WHERE user_id=? AND old_article_id=?",user,old);
  if(!migrated.isEmpty()){
   BusinessException.require(Db.number(migrated.get(0).get("newArticleId"))==target,409,"替换目标已变化或不可见，请重新查看");
   return;
  }
  var follow=db.one("SELECT id FROM user_follow WHERE user_id=? AND target_type='ARTICLE' AND target_id=? AND deleted_at IS NULL FOR UPDATE",user,old);
  follow(user,"ARTICLE",target,true);db.update("UPDATE user_follow SET deleted_at=UTC_TIMESTAMP() WHERE id=?",follow.get("id"));
  db.audit(user,"CUSTOMER","FOLLOW_REPLACEMENT_ACCEPT","ARTICLE",old,Map.of("targetId",Long.toString(target)));
 }
 @Transactional public void follow(long user,String type,long id,boolean enabled){
  reminders.lock();db.one("SELECT tenant_id FROM article_replacement_guard WHERE tenant_id='000000' FOR UPDATE");
  BusinessException.require(Set.of("KEYWORD","ARTICLE","CATEGORY","LABEL").contains(type),422,"订阅类型不支持");
  if(enabled){if(type.equals("LABEL"))db.one("SELECT l.id FROM content_label l JOIN content_category c ON c.id=l.category_id WHERE l.id=? AND l.status='ENABLED' AND l.tenant_id='000000' AND l.deleted_at IS NULL AND c.status='ENABLED' AND c.deleted_at IS NULL",id);else if(type.equals("ARTICLE"))articles.readable(id);else if(type.equals("KEYWORD"))db.one("SELECT id FROM keyword WHERE id=? AND status='ENABLED' AND tenant_id='000000' AND deleted_at IS NULL",id);else db.one("SELECT id FROM content_category WHERE id=? AND status='ENABLED' AND tenant_id='000000' AND deleted_at IS NULL",id);
   db.update("INSERT INTO user_follow(id,user_id,target_type,target_id) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE deleted_at=NULL",db.id(),user,type,id);
  }else db.update("UPDATE user_follow SET deleted_at=UTC_TIMESTAMP() WHERE user_id=? AND target_type=? AND target_id=?",user,type,id);
  if(type.equals("KEYWORD")&&enabled)reminders.daily(user,type,id);
  if(!enabled&&Set.of("ARTICLE","KEYWORD").contains(type))db.update("UPDATE reminder_tracking SET enabled=0,lock_version=lock_version+1 WHERE user_id=? AND target_type=? AND target_id=? AND enabled=1",user,type,id);
  db.audit(user,"CUSTOMER","FOLLOW_SET",type,id,Map.of("enabled",enabled));
 }
 public List<Map<String,Object>> follows(long user){var rows=db.rows("SELECT f.*,COALESCE(k.display_name,c.name,a.title,l.name) name,COALESCE(p.hidden,0) hidden,COALESCE(p.push_enabled,1) push_enabled FROM user_follow f LEFT JOIN keyword k ON f.target_type='KEYWORD' AND k.id=f.target_id LEFT JOIN content_category c ON f.target_type='CATEGORY' AND c.id=f.target_id LEFT JOIN article a ON f.target_type='ARTICLE' AND a.id=f.target_id LEFT JOIN content_label l ON f.target_type='LABEL' AND l.id=f.target_id LEFT JOIN subscription_box_preference p ON p.follow_id=f.id AND p.user_id=f.user_id WHERE f.user_id=? AND f.deleted_at IS NULL ORDER BY f.created_at DESC,f.id DESC LIMIT 200",user);for(var row:rows)row.put("boxKind",Set.of("CATEGORY","LABEL").contains(row.get("targetType"))?"CATEGORY":"ARTICLE".equals(row.get("targetType"))?"FOLLOWING":"FOLLOWING");attachLabels(user,rows);return rows;}
 private void attachLabels(long user,List<Map<String,Object>> follows){
  if(follows.isEmpty())return;
  String placeholders=String.join(",",Collections.nCopies(follows.size(),"?"));
  var args=new ArrayList<Object>();args.add(user);for(var f:follows)args.add(f.get("id"));
  var links=db.rows("SELECT DISTINCT f.id follow_id,l.id,l.name,c.id category_id,c.name category_name,l.sort_order FROM user_follow f JOIN content_label l ON ((f.target_type='LABEL' AND f.target_id=l.id) OR (f.target_type='ARTICLE' AND EXISTS(SELECT 1 FROM article_label_rel al JOIN article a ON a.id=al.article_id WHERE al.article_id=f.target_id AND al.label_id=l.id AND "+ArticleAccess.READABLE+")) OR (f.target_type='KEYWORD' AND (EXISTS(SELECT 1 FROM label_keyword_curation ck WHERE ck.label_id=l.id AND ck.keyword_id=f.target_id) OR EXISTS(SELECT 1 FROM article_keyword_rel ak JOIN article_label_rel al ON al.article_id=ak.article_id JOIN article a ON a.id=ak.article_id WHERE ak.keyword_id=f.target_id AND al.label_id=l.id AND "+ArticleAccess.CURRENT+")))) JOIN content_category c ON c.id=l.category_id WHERE f.user_id=? AND f.id IN ("+placeholders+") AND l.tenant_id='000000' AND l.status='ENABLED' AND l.deleted_at IS NULL AND c.tenant_id='000000' AND c.status='ENABLED' AND c.deleted_at IS NULL ORDER BY l.sort_order,l.id",args.toArray());
  for(var f:follows)f.put("labels",links.stream().filter(l->Objects.toString(l.get("followId")).equals(Objects.toString(f.get("id")))).toList());
 }
 @Transactional public void hide(long user,long follow,boolean hidden){db.one("SELECT id FROM user_follow WHERE id=? AND user_id=? AND deleted_at IS NULL",follow,user);db.update("INSERT INTO subscription_box_preference(user_id,follow_id,hidden) VALUES(?,?,?) ON DUPLICATE KEY UPDATE hidden=VALUES(hidden)",user,follow,hidden);db.audit(user,"CUSTOMER","SUBSCRIPTION_HIDE","FOLLOW",follow,Map.of("hidden",hidden));}
 @Transactional public void push(long user,long follow,boolean enabled){
  db.one("SELECT id FROM user_follow WHERE id=? AND user_id=? AND deleted_at IS NULL",follow,user);
  db.update("INSERT INTO subscription_box_preference(user_id,follow_id,push_enabled) VALUES(?,?,?) ON DUPLICATE KEY UPDATE push_enabled=VALUES(push_enabled)",user,follow,enabled);
  db.audit(user,"CUSTOMER","BOX_PUSH_SET","FOLLOW",follow,Map.of("enabled",enabled));
 }
 public List<Map<String,Object>> boxes(long user){var rows=follows(user);for(var f:rows){var items=db.rows("SELECT a.id,a.title,a.content_type,a.published_at,a.current_version_id,IF(r.read_version_id=a.current_version_id,0,1) unread FROM article a LEFT JOIN user_read_state r ON r.article_id=a.id AND r.user_id=? WHERE "+ArticleAccess.CURRENT+" AND ((?='ARTICLE' AND a.id=?) OR (?='KEYWORD' AND EXISTS(SELECT 1 FROM article_keyword_rel k WHERE k.article_id=a.id AND k.keyword_id=?)) OR (?='CATEGORY' AND EXISTS(SELECT 1 FROM article_category_rel c WHERE c.article_id=a.id AND c.category_id=?)) OR (?='LABEL' AND EXISTS(SELECT 1 FROM article_label_rel lr JOIN content_label l ON l.id=lr.label_id JOIN content_category lc ON lc.id=l.category_id WHERE lr.article_id=a.id AND lr.label_id=? AND l.status='ENABLED' AND l.deleted_at IS NULL AND lc.status='ENABLED' AND lc.deleted_at IS NULL))) ORDER BY a.published_at DESC,a.id DESC LIMIT 100",user,f.get("targetType"),f.get("targetId"),f.get("targetType"),f.get("targetId"),f.get("targetType"),f.get("targetId"),f.get("targetType"),f.get("targetId"));if(Db.number(f.get("pushEnabled"))==0)items=List.of();f.put("items",items);f.put("unreadCount",items.stream().filter(i->Db.number(i.get("unread"))==1).count());if("ARTICLE".equals(f.get("targetType"))){try{var replacement=articles.replacement(Db.number(f.get("targetId")));f.put("replacement",replacement);if(replacement.status()!=com.sunshine.yunji.content.article.domain.ReplacementView.Status.NONE)f.put("boxKind","REPLACEMENT");}catch(BusinessException e){if(e.status!=404)throw e;}}}
  for(var notice:db.rows("SELECT n.*,a.title FROM user_replacement_notice n JOIN article a ON a.id=n.old_article_id WHERE n.user_id=? ORDER BY n.created_at DESC,n.old_article_id DESC LIMIT 100",user)){
   var box=new LinkedHashMap<String,Object>();box.put("id",notice.get("followId"));box.put("userId",Long.toString(user));box.put("targetType","ARTICLE");box.put("targetId",notice.get("oldArticleId"));box.put("name",notice.get("title"));box.put("createdAt",notice.get("createdAt"));box.put("hidden",false);box.put("pushEnabled",true);box.put("boxKind","REPLACEMENT");box.put("items",List.of());box.put("unreadCount",0);box.put("replacement",articles.replacement(Db.number(notice.get("oldArticleId"))));rows.add(box);
  }
  return rows;}
}
