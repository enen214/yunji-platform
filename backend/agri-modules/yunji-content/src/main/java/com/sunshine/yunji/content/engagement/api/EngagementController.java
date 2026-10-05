package com.sunshine.yunji.content.engagement.api;
import com.sunshine.yunji.content.engagement.application.EngagementService;
import com.sunshine.yunji.content.identity.application.Actors;
import com.sunshine.yunji.content.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.Map;
@RestController
public class EngagementController {
 private final EngagementService s;private final Actors actors;
 public EngagementController(EngagementService s,Actors actors){this.s=s;this.actors=actors;}
 public record State(boolean enabled){}public record Read(@Positive long versionId){}public record Report(@NotBlank String type,@NotBlank @Size(max=1000) String reason){}public record Feedback(@NotBlank @Size(max=2000) String description){}public record Event(@NotBlank String eventId,@NotBlank String type,Long objectId,Instant occurredAt,Map<String,Object> payload){}public record Decision(String status){}
 @PutMapping("/api/v1/me/favorites/{id}") public ApiResponse<?> favorite(HttpServletRequest r,@PathVariable long id,@RequestBody State b){s.favorite(actors.customer(r),id,b.enabled);return ApiResponse.ok(null);}
 @GetMapping("/api/v1/me/favorites") public ApiResponse<?> favorites(HttpServletRequest r){return ApiResponse.ok(s.favorites(actors.customer(r)));}
 @PostMapping("/api/v1/me/history/{id}") public ApiResponse<?> browse(HttpServletRequest r,@PathVariable long id){s.browse(actors.customer(r),id);return ApiResponse.ok(null);}
 @GetMapping("/api/v1/me/history") public ApiResponse<?> history(HttpServletRequest r){return ApiResponse.ok(s.history(actors.customer(r)));}
 @DeleteMapping("/api/v1/me/history") public ApiResponse<?> clear(HttpServletRequest r){s.clearHistory(actors.customer(r));return ApiResponse.ok(null);}
 @PutMapping("/api/v1/me/read/{id}") public ApiResponse<?> read(HttpServletRequest r,@PathVariable long id,@Valid @RequestBody Read b){s.read(actors.customer(r),id,b.versionId);return ApiResponse.ok(null);}
 @PostMapping("/api/v1/me/reports/{id}") public ApiResponse<?> report(HttpServletRequest r,@PathVariable long id,@Valid @RequestBody Report b){return ApiResponse.ok(s.report(actors.customer(r),id,b.type,b.reason));}
 @PostMapping("/api/v1/me/feedback") public ApiResponse<?> feedback(HttpServletRequest r,@Valid @RequestBody Feedback b){return ApiResponse.ok(s.feedback(actors.customer(r),b.description));}
 @GetMapping("/api/v1/me/feedback") public ApiResponse<?> feedback(HttpServletRequest r){return ApiResponse.ok(s.feedback(actors.customer(r)));}
 @PostMapping("/api/v1/me/events") public ApiResponse<?> event(HttpServletRequest r,@Valid @RequestBody Event b){s.event(actors.customer(r),b.eventId,b.type,b.objectId,b.occurredAt,b.payload);return ApiResponse.ok(null);}
 @GetMapping("/api/v1/admin/moderation/{kind}") public ApiResponse<?> moderation(@PathVariable String kind){return ApiResponse.ok(s.moderation(kind));}
 @PostMapping("/api/v1/admin/moderation/{kind}/{id}") public ApiResponse<?> handle(@PathVariable String kind,@PathVariable long id,@RequestBody Decision b){s.handle(kind,id,b.status);return ApiResponse.ok(null);}
}
