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
 /**
  * 旧提醒模型（notification_rule / notification_binding / notification_delivery 等）已不再对 C 端开放，
  * 这里只保留一个能力探测端点给管理端「投递中心」用（apps/admin/src/views/DeliveryCenter.vue 正在调用）。
  * 下线条件：管理端投递中心迁移到 reminders/capabilities 后，本控制器可整类删除。
  * Quota balances, delivery ledgers and reconfirmation tools are internal-only and never exposed to customers.
  */
 @GetMapping("/api/v1/admin/notifications/capabilities") public ApiResponse<Capabilities> capabilities(){return ApiResponse.ok(ViewMapper.of(service.capabilities(),Capabilities.class));}
}
