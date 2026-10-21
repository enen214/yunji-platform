package com.sunshine.yunji.content.article.domain;

public record ArticleDetail(ArticleCard article, String richText, String sourceUrl, String versionId, String interpretation, String originalText,
                            java.util.List<Topic> labels,java.util.List<Topic> keywords) {
    public record Topic(String id,String name) {}
}
