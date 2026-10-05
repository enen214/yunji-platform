package com.sunshine.yunji.content.article.application;

import com.sunshine.yunji.content.article.domain.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ArticleQueryService {
    private final ArticleRepository repository;
    private final String tenantId;
    public ArticleQueryService(ArticleRepository repository, @Value("${yunji.public-tenant-id:000000}") String tenantId) {
        this.repository = repository; this.tenantId = tenantId;
    }
    public ArticlePage page(int pageNum,int pageSize,String q,Long categoryId,Long organizationId,String cursor,String snapshotAt) {
        return repository.page(tenantId,pageNum,pageSize,q,categoryId,organizationId,cursor,snapshotAt);
    }
    public ArticleDetail detail(long id) {
        return repository.detail(tenantId,id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"内容不存在或不可见"));
    }
}
