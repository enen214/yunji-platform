package com.sunshine.yunji.content.notification.api;
import com.sunshine.yunji.content.notification.application.NotificationService;
import com.sunshine.yunji.content.identity.application.Actors;
import com.sunshine.yunji.content.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
@RestController
public class NotificationController {
 private final NotificationService s;private final Actors actors;
 public NotificationController(NotificationService s,Actors actors){this.s=s;this.actors=actors;}
 @GetMapping("/api/v1/me/notifications/rules") public ApiResponse<?> rules(HttpServletRequest r){return ApiResponse.ok(s.rules(actors.customer(r)));}
 @PostMapping("/api/v1/me/notifications/rules") public ApiResponse<?> create(HttpServletRequest r,@RequestBody NotificationService.Rule b){return ApiResponse.ok(s.rule(actors.customer(r),null,b));}
 @PutMapping("/api/v1/me/notifications/rules/{id}") public ApiResponse<?> edit(HttpServletRequest r,@PathVariable long id,@RequestBody NotificationService.Rule b){return ApiResponse.ok(s.rule(actors.customer(r),id,b));}
 @DeleteMapping("/api/v1/me/notifications/rules/{id}") public ApiResponse<?> cancel(HttpServletRequest r,@PathVariable long id){s.cancel(actors.customer(r),id);return ApiResponse.ok(null);}
 @GetMapping("/api/v1/me/notifications/status") public ApiResponse<?> status(HttpServletRequest r){return ApiResponse.ok(s.status(actors.customer(r)));}
 @GetMapping("/api/v1/me/notifications/deliveries") public ApiResponse<?> deliveries(HttpServletRequest r){return ApiResponse.ok(s.deliveries(actors.customer(r)));}
 @PostMapping("/api/local/notifications/authorization") public ApiResponse<?> authorize(HttpServletRequest r,@RequestHeader(value="X-Local-Secret",required=false) String secret,@RequestBody NotificationService.Authorization b){return ApiResponse.ok(s.authorizeLocal(actors.customer(r),b,secret));}
 @PostMapping("/api/v1/admin/notifications/tick") public ApiResponse<?> tick(){return ApiResponse.ok(s.tick());}
 public record Reconcile(String outcome,String evidence){}
 @PostMapping("/api/v1/admin/notifications/{id}/reconcile") public ApiResponse<?> reconcile(@PathVariable long id,@RequestBody Reconcile b){return ApiResponse.ok(s.reconcile(id,b.outcome,b.evidence));}
 @GetMapping("/api/v1/admin/notifications/ledger") public ApiResponse<?> ledger(){return ApiResponse.ok(s.ledger());}
}
