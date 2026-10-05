package com.sunshine.yunji.content.catalog.api;
import com.sunshine.yunji.content.catalog.application.CatalogCommands;
import com.sunshine.yunji.content.shared.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1/admin/catalog")
public class CatalogAdminController {
 private final CatalogCommands service;
 public CatalogAdminController(CatalogCommands service){this.service=service;}
 @GetMapping("/{kind}") public ApiResponse<?> list(@PathVariable String kind){return ApiResponse.ok(service.list(kind));}
 @PostMapping("/{kind}") public ApiResponse<?> create(@PathVariable String kind,@Valid @RequestBody CatalogCommands.Item b){return ApiResponse.ok(service.save(kind,null,b));}
 @PutMapping("/{kind}/{id}") public ApiResponse<?> edit(@PathVariable String kind,@PathVariable long id,@Valid @RequestBody CatalogCommands.Item b){return ApiResponse.ok(service.save(kind,id,b));}
 @DeleteMapping("/{kind}/{id}") public ApiResponse<?> delete(@PathVariable String kind,@PathVariable long id){service.delete(kind,id);return ApiResponse.ok(null);}
 public record Alias(String alias){}public record Blacklist(String keyword,String reason){}
 @PostMapping("/keywords/{id}/aliases") public ApiResponse<?> alias(@PathVariable long id,@RequestBody Alias b){return ApiResponse.ok(service.alias(id,b.alias));}
 @PostMapping("/blacklist") public ApiResponse<?> blacklist(@RequestBody Blacklist b){service.blacklist(b.keyword,b.reason);return ApiResponse.ok(null);}
}
