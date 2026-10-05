package com.sunshine.yunji.content.activity.api;
import com.sunshine.yunji.content.activity.application.ActivityService;
import com.sunshine.yunji.content.identity.application.Actors;
import com.sunshine.yunji.content.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
@RestController
public class ActivityController {
 private final ActivityService s;private final Actors actors;
 public ActivityController(ActivityService s,Actors actors){this.s=s;this.actors=actors;}
 @GetMapping("/api/v1/activities") public ApiResponse<?> list(){return ApiResponse.ok(s.list());}
 @GetMapping("/api/v1/activities/{id}") public ApiResponse<?> detail(@PathVariable long id){return ApiResponse.ok(s.detail(id));}
 @PostMapping("/api/v1/me/activities/{id}/registration") public ApiResponse<?> register(HttpServletRequest r,@PathVariable long id,@RequestBody ActivityService.Registration b){return ApiResponse.ok(s.register(actors.customer(r),id,b));}
 @DeleteMapping("/api/v1/me/activities/{id}/registration") public ApiResponse<?> cancel(HttpServletRequest r,@PathVariable long id){s.cancel(actors.customer(r),id);return ApiResponse.ok(null);}
 @GetMapping("/api/v1/me/registrations") public ApiResponse<?> mine(HttpServletRequest r){return ApiResponse.ok(s.mine(actors.customer(r)));}
 @PostMapping("/api/v1/admin/activities") public ApiResponse<?> create(@Valid @RequestBody ActivityService.Config b){return ApiResponse.ok(s.save(null,b));}
 @PutMapping("/api/v1/admin/activities/{id}") public ApiResponse<?> edit(@PathVariable long id,@Valid @RequestBody ActivityService.Config b){return ApiResponse.ok(s.save(id,b));}
 @GetMapping("/api/v1/admin/activities") public ApiResponse<?> adminList(){return ApiResponse.ok(s.adminList());}
 @GetMapping("/api/v1/admin/activities/{id}") public ApiResponse<?> adminDetail(@PathVariable long id){return ApiResponse.ok(s.adminDetail(id));}
}
