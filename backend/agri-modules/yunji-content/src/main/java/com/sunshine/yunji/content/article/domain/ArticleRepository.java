package com.sunshine.yunji.content.article.domain;

import java.util.Optional;
public interface ArticleRepository {
    ArticlePage page(String tenantId, int pageNum, int pageSize, String q, Long categoryId, Long organizationId, Long customerId, boolean hotOnly, String cursor, String snapshotAt);
    Optional<ArticleDetail> detail(String tenantId, long id);
}
