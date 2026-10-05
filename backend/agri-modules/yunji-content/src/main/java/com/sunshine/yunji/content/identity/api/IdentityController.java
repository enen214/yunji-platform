package com.sunshine.yunji.content.identity.api;

import com.sunshine.yunji.content.identity.application.*;
import com.sunshine.yunji.content.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import com.sunshine.yunji.content.identity.infrastructure.WechatGateway;

@RestController
public class IdentityController {
    private final IdentityService service;private final Actors actors;private final WechatGateway wechat;
    public IdentityController(IdentityService service,Actors actors,WechatGateway wechat){this.service=service;this.actors=actors;this.wechat=wechat;}
    public record CodeRequest(@Positive long userId,@NotBlank String appId){}
    public record LoginRequest(@NotBlank @Size(max=100) String code,@NotBlank @Size(max=100) String appId){}
    public record ProfileRequest(@NotBlank @Size(max=100) String nickname,Long organizationId){}
    public record ConsentRequest(@Positive long versionId,@NotBlank String type){}
    public record CloseRequest(@NotBlank String confirmation){}
    @PostMapping("/api/local/login-codes") public ApiResponse<?> code(@RequestHeader(value="X-Local-Secret",required=false) String secret,@Valid @RequestBody CodeRequest b){return ApiResponse.ok(service.issueCode(secret,b.userId,b.appId));}
    @PostMapping("/api/v1/auth/customer/local") public ApiResponse<?> login(@Valid @RequestBody LoginRequest b){return ApiResponse.ok(service.localLogin(b.code,b.appId));}
    @PostMapping("/api/v1/auth/customer/wechat") public ApiResponse<?> wechat(@Valid @RequestBody LoginRequest b){return ApiResponse.ok(service.isLocal()?service.localWechat(b.code,b.appId):service.providerLogin(wechat.exchange(b.code,b.appId)));}
    @PostMapping("/api/v1/auth/customer/logout") public ApiResponse<?> logout(HttpServletRequest r){actors.customer(r);service.logout(r.getHeader("Authorization").substring(7));return ApiResponse.ok(null);}
    @GetMapping("/api/v1/me/profile") public ApiResponse<?> profile(HttpServletRequest r){return ApiResponse.ok(service.profile(actors.customer(r)));}
    @PutMapping("/api/v1/me/profile") public ApiResponse<?> profile(HttpServletRequest r,@Valid @RequestBody ProfileRequest b){return ApiResponse.ok(service.profile(actors.customer(r),b.nickname,b.organizationId));}
    @PostMapping("/api/v1/me/consents") public ApiResponse<?> consent(HttpServletRequest r,@Valid @RequestBody ConsentRequest b){service.consent(actors.customer(r),b.versionId,b.type);return ApiResponse.ok(null);}
    @DeleteMapping("/api/v1/me/account") public ApiResponse<?> close(HttpServletRequest r,@Valid @RequestBody CloseRequest b){service.close(actors.customer(r),b.confirmation);return ApiResponse.ok(null);}
    @GetMapping("/api/v1/admin/session") public ApiResponse<?> staff(){var a=actors.staff();return ApiResponse.ok(Map.of("userId",Long.toString(a.id()),"departmentId",Long.toString(a.department()),"realm","STAFF","superAdmin",a.admin(),"permissions",a.permissions()));}
}
