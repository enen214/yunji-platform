package com.sunshine.yunji.content.article.application;

import com.sunshine.yunji.content.article.domain.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import com.sunshine.yunji.content.identity.application.Actors;

@Service
public class ArticleQueryService {
    private final ArticleRepository repository;
    private final String tenantId; private final Actors actors;
    public ArticleQueryService(ArticleRepository repository, @Value("${yunji.public-tenant-id:000000}") String tenantId, Actors actors) {
        this.repository = repository; this.tenantId = tenantId; this.actors=actors;
    }
    public ArticlePage page(int pageNum,int pageSize,String q,Long categoryId,Long organizationId,String cursor,String snapshotAt) {
        return repository.page(tenantId,pageNum,pageSize,q,categoryId,organizationId,null,false,cursor,snapshotAt);
    }
    public ArticlePage page(HttpServletRequest request,int pageNum,int pageSize,String q,Long categoryId,Long organizationId,boolean hotOnly,String cursor,String snapshotAt) {
        return repository.page(tenantId,pageNum,pageSize,q,categoryId,organizationId,actors.optionalCustomer(request),hotOnly,cursor,snapshotAt);
    }
    public ArticlePage search(HttpServletRequest request,int pageNum,int pageSize,String q,Long categoryId,Long organizationId,String cursor,String snapshotAt,ArticleFilter filter) {
        com.sunshine.yunji.content.shared.BusinessException.require(filter.contentTypes().size()<=6&&filter.contentTypes().stream().allMatch(java.util.Set.of("BASIC","NOTICE","GUIDE","ACTIVITY","REVIEW","RESOURCE")::contains),422,"内容类型错误");
        return repository.search(tenantId,pageNum,pageSize,q,categoryId,organizationId,actors.optionalCustomer(request),false,cursor,snapshotAt,filter);
    }
    public ArticleDetail detail(long id) {
        return repository.detail(tenantId,id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"内容不存在或不可见"));
    }
}
