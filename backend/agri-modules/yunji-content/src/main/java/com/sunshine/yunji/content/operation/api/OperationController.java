package com.sunshine.yunji.content.operation.api;
import com.sunshine.yunji.content.operation.application.OperationService;
import com.sunshine.yunji.content.shared.*;
import org.springframework.web.bind.annotation.*;
@RestController
public class OperationController {
 private final OperationService s;public OperationController(OperationService s){this.s=s;}
 @GetMapping("/api/v1/home") public ApiResponse<?> home(){return ApiResponse.ok(s.home());}
 @GetMapping("/api/v1/pages/{key}") public ApiResponse<?> page(@PathVariable String key){return ApiResponse.ok(s.page(key));}
 @GetMapping("/api/v1/admin/operation/banners") public ApiResponse<?> banners(){return ApiResponse.ok(s.banners());}
 @PostMapping("/api/v1/admin/operation/banners") public ApiResponse<?> banner(@RequestBody OperationService.Banner b){return ApiResponse.ok(s.banner(null,b));}
 @PutMapping("/api/v1/admin/operation/banners/{id}") public ApiResponse<?> edit(@PathVariable long id,@RequestBody OperationService.Banner b){return ApiResponse.ok(s.banner(id,b));}
 @DeleteMapping("/api/v1/admin/operation/banners/{id}") public ApiResponse<?> delete(@PathVariable long id){s.deleteBanner(id);return ApiResponse.ok(null);}
 @GetMapping("/api/v1/admin/operation/recommendations") public ApiResponse<?> recs(){return ApiResponse.ok(s.recommendations());}
 @PostMapping("/api/v1/admin/operation/recommendations") public ApiResponse<?> rec(@RequestBody OperationService.Recommend b){return ApiResponse.ok(s.recommend(b));}
 @DeleteMapping("/api/v1/admin/operation/recommendations/{id}") public ApiResponse<?> deleteRec(@PathVariable long id){s.deleteRecommendation(id);return ApiResponse.ok(null);}
 @GetMapping("/api/v1/admin/operation/pages") public ApiResponse<?> pages(){return ApiResponse.ok(s.pages());}
 @PostMapping("/api/v1/admin/operation/pages") public ApiResponse<?> publish(@RequestBody OperationService.Page b){return ApiResponse.ok(s.page(b));}
 @PostMapping("/api/v1/admin/operation/activity-columns") public ApiResponse<?> column(@RequestBody OperationService.Column b){return ApiResponse.ok(s.column(b));}
 @GetMapping("/api/v1/admin/audit") public ApiResponse<?> audit(){return ApiResponse.ok(s.audit());}
}
