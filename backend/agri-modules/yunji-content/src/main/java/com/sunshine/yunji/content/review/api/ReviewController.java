package com.sunshine.yunji.content.review.api;
import com.sunshine.yunji.content.review.application.ReviewService;
import com.sunshine.yunji.content.identity.application.Actors;
import com.sunshine.yunji.content.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
@RestController
public class ReviewController {
 private final ReviewService s;private final Actors actors;
 public ReviewController(ReviewService s,Actors actors){this.s=s;this.actors=actors;}
 @GetMapping("/api/v1/review-campaigns") public ApiResponse<?> campaigns(){return ApiResponse.ok(s.campaigns());}
 @GetMapping("/api/v1/review-campaigns/{id}") public ApiResponse<?> campaign(@PathVariable long id){return ApiResponse.ok(s.campaign(id,true));}
 @GetMapping("/api/v1/me/review-campaigns/{id}/eligibility") public ApiResponse<?> eligibility(HttpServletRequest r,@PathVariable long id){return ApiResponse.ok(s.eligibility(actors.customer(r),id));}
 @PostMapping("/api/v1/me/review-campaigns/{id}/draft") public ApiResponse<?> draft(HttpServletRequest r,@PathVariable long id,@RequestBody ReviewService.Materials b){return ApiResponse.ok(s.draft(actors.customer(r),id,b));}
 @GetMapping("/api/v1/me/review-applications") public ApiResponse<?> mine(HttpServletRequest r){return ApiResponse.ok(s.mine(actors.customer(r)));}
 @GetMapping("/api/v1/me/review-applications/{id}") public ApiResponse<?> detail(HttpServletRequest r,@PathVariable long id){return ApiResponse.ok(s.mineDetail(actors.customer(r),id));}
 @PostMapping("/api/v1/me/review-applications/{id}/actions") public ApiResponse<?> action(HttpServletRequest r,@PathVariable long id,@Valid @RequestBody ReviewService.Action b){return ApiResponse.ok(s.action(actors.customer(r),id,b));}
 @PostMapping("/api/v1/admin/review-campaigns") public ApiResponse<?> create(@Valid @RequestBody ReviewService.Campaign b){return ApiResponse.ok(s.create(b));}
 @GetMapping("/api/v1/admin/review-campaigns") public ApiResponse<?> adminList(){return ApiResponse.ok(s.adminCampaigns());}
 @GetMapping("/api/v1/admin/review-campaigns/{id}") public ApiResponse<?> adminCampaign(@PathVariable long id){return ApiResponse.ok(s.adminCampaign(id));}
 @PutMapping("/api/v1/admin/review-campaigns/{id}") public ApiResponse<?> editCampaign(@PathVariable long id,@Valid @RequestBody ReviewService.CampaignUpdate b){return ApiResponse.ok(s.updateCampaign(id,b));}
 @GetMapping("/api/v1/admin/review-applications") public ApiResponse<?> queue(){return ApiResponse.ok(s.queue());}
 @GetMapping("/api/v1/admin/review-applications/{id}") public ApiResponse<?> staffDetail(@PathVariable long id){return ApiResponse.ok(s.staffDetail(id));}
 @PostMapping("/api/v1/admin/review-applications/{id}/decisions") public ApiResponse<?> decide(@PathVariable long id,@Valid @RequestBody ReviewService.Action b){return ApiResponse.ok(s.decide(id,b));}
}
