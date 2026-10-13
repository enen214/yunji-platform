package com.sunshine.yunji.content.article.domain;
import java.util.List;
public record ArticleFilter(String contentType, List<Long> labelIds, Long keywordId, Boolean includeExpired) {
 public static ArticleFilter legacy(){return new ArticleFilter(null,List.of(),null,null);}
}
