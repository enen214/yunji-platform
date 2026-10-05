package com.sunshine.yunji.content.article.application;
import com.sunshine.yunji.content.shared.Db;
import org.springframework.stereotype.Service;
import java.util.Map;
@Service
public class ArticleAccess {
 public static final String VISIBLE=" a.tenant_id='000000' AND a.deleted_at IS NULL AND a.status='PUBLISHED' AND a.visibility='PUBLIC' AND a.published_at<=UTC_TIMESTAMP() AND (a.effective_from IS NULL OR a.effective_from<=UTC_TIMESTAMP()) AND (a.effective_to IS NULL OR a.effective_to>UTC_TIMESTAMP()) AND a.current_version_id IS NOT NULL ";
 private final Db db;public ArticleAccess(Db db){this.db=db;}
 public Map<String,Object> visible(long id){return db.one("SELECT a.id,a.title,a.current_version_id FROM article a WHERE "+VISIBLE+" AND a.id=?",id);}
 public java.util.List<Map<String,Object>> archive(){return db.rows("SELECT a.id,a.title,a.summary,a.current_version_id,a.effective_to FROM article a WHERE a.tenant_id='000000' AND a.status='PUBLISHED' AND a.visibility='PUBLIC' AND a.deleted_at IS NULL AND a.published_at<=UTC_TIMESTAMP() AND a.effective_to<=UTC_TIMESTAMP() AND a.current_version_id IS NOT NULL ORDER BY a.effective_to DESC,a.id DESC LIMIT 100");}
}
