package com.sunshine.yunji.content.subscription.api;
import com.sunshine.yunji.content.subscription.application.SubscriptionService;
import com.sunshine.yunji.content.identity.application.Actors;
import com.sunshine.yunji.content.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/me")
public class SubscriptionController {
 private final SubscriptionService s;private final Actors actors;
 public SubscriptionController(SubscriptionService s,Actors actors){this.s=s;this.actors=actors;}
 public record State(boolean enabled){}public record Hidden(boolean hidden){}
 @PutMapping("/follows/{type}/{id}") public ApiResponse<?> follow(HttpServletRequest r,@PathVariable String type,@PathVariable long id,@RequestBody State b){s.follow(actors.customer(r),type,id,b.enabled);return ApiResponse.ok(null);}
 @GetMapping("/follows") public ApiResponse<?> list(HttpServletRequest r){return ApiResponse.ok(s.follows(actors.customer(r)));}
 @GetMapping("/subscription-boxes") public ApiResponse<?> boxes(HttpServletRequest r){return ApiResponse.ok(s.boxes(actors.customer(r)));}
 @PutMapping("/subscription-boxes/{id}/hidden") public ApiResponse<?> hide(HttpServletRequest r,@PathVariable long id,@RequestBody Hidden b){s.hide(actors.customer(r),id,b.hidden);return ApiResponse.ok(null);}
}
