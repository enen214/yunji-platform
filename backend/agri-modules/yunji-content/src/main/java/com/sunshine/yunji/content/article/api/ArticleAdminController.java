package com.sunshine.yunji.content.article.api;
import com.sunshine.yunji.content.article.application.ArticleCommands;
import com.sunshine.yunji.content.shared.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1/admin/articles")
public class ArticleAdminController {
    private final ArticleCommands service;
    public ArticleAdminController(ArticleCommands service){this.service=service;}
    @GetMapping public ApiResponse<?> list(){return ApiResponse.ok(service.list());}
    @GetMapping("/{id}") public ApiResponse<?> detail(@PathVariable long id){return ApiResponse.ok(service.detail(id));}
    @PostMapping public ApiResponse<?> create(@Valid @RequestBody ArticleCommands.Draft body){return ApiResponse.ok(service.create(body));}
    @PostMapping("/{id}/versions") public ApiResponse<?> edit(@PathVariable long id,@Valid @RequestBody ArticleCommands.Draft body){return ApiResponse.ok(service.edit(id,body));}
    @PostMapping("/{id}/transitions") public ApiResponse<?> transition(@PathVariable long id,@Valid @RequestBody ArticleCommands.Transition body){return ApiResponse.ok(service.transition(id,body));}
    public record Replacement(long newArticleId){}
    @PostMapping("/{id}/replacement") public ApiResponse<?> replace(@PathVariable long id,@RequestBody Replacement body){return ApiResponse.ok(service.replace(id,body.newArticleId));}
}
