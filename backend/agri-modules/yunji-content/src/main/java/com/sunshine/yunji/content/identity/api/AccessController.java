package com.sunshine.yunji.content.identity.api;
import com.sunshine.yunji.content.identity.application.AccessManagement;
import com.sunshine.yunji.content.shared.*;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/admin/access/users")
public class AccessController {
 private final AccessManagement s;public AccessController(AccessManagement s){this.s=s;}
 @GetMapping public ApiResponse<?> list(){return ApiResponse.ok(s.users());}
 @PutMapping("/{id}/scope") public ApiResponse<?> scope(@PathVariable long id,@RequestBody AccessManagement.Scope b){s.scope(id,b);return ApiResponse.ok(null);}
}
