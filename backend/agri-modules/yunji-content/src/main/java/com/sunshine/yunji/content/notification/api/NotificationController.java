package com.sunshine.yunji.content.notification.api;
import com.sunshine.yunji.content.notification.application.NotificationService;
import com.sunshine.yunji.content.shared.ApiResponse;
import com.sunshine.yunji.content.shared.contract.ViewMapper;
import org.springframework.web.bind.annotation.*;
@RestController
public class NotificationController {
 private final NotificationService service;
 public NotificationController(NotificationService service){this.service=service;}
 public record Capabilities(boolean localSimulation,boolean realProviderReady,boolean wecomReady,boolean wechatReady){}
 /** Quota balances, delivery ledgers and reconfirmation tools are internal-only and never exposed to customers. */
 @GetMapping("/api/v1/admin/notifications/capabilities") public ApiResponse<Capabilities> capabilities(){return ApiResponse.ok(ViewMapper.of(service.capabilities(),Capabilities.class));}
}
