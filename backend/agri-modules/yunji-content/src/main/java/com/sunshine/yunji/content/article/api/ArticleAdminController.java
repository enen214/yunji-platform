package com.sunshine.yunji.content.article.api;
import com.sunshine.yunji.content.article.application.ArticleCommands;
import com.sunshine.yunji.content.shared.*;
import jakarta.validation.Valid;
import com.sunshine.yunji.content.shared.contract.*;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1/admin/articles")
public class ArticleAdminController {
    private final ArticleCommands service;
    public ArticleAdminController(ArticleCommands service){this.service=service;}
    @GetMapping public ApiResponse<java.util.List<Views.ArticleAdminView>> list(){return ApiResponse.ok(ViewMapper.list(service.list(),Views.ArticleAdminView.class));}
    @GetMapping("/{id}") public ApiResponse<Views.ArticleAdminView> detail(@PathVariable long id){return ApiResponse.ok(ViewMapper.of(service.detail(id),Views.ArticleAdminView.class));}
    @PostMapping public ApiResponse<Views.ArticleAdminView> create(@Valid @RequestBody ArticleCommands.Draft body){return ApiResponse.ok(ViewMapper.of(service.create(body),Views.ArticleAdminView.class));}
    @PostMapping("/{id}/versions") public ApiResponse<Views.ArticleAdminView> edit(@PathVariable long id,@Valid @RequestBody ArticleCommands.Draft body){return ApiResponse.ok(ViewMapper.of(service.edit(id,body),Views.ArticleAdminView.class));}
    @PostMapping("/{id}/transitions") public ApiResponse<Views.ArticleAdminView> transition(@PathVariable long id,@Valid @RequestBody ArticleCommands.Transition body){return ApiResponse.ok(ViewMapper.of(service.transition(id,body),Views.ArticleAdminView.class));}
    public record Replacement(long newArticleId){}
    @PostMapping("/{id}/replacement") public ApiResponse<Views.ReplacementResultView> replace(@PathVariable long id,@RequestBody Replacement body){return ApiResponse.ok(ViewMapper.of(service.replace(id,body.newArticleId),Views.ReplacementResultView.class));}
}
