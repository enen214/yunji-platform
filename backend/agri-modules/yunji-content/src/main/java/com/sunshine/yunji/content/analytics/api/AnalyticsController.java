package com.sunshine.yunji.content.analytics.api;
import com.sunshine.yunji.content.analytics.application.AnalyticsService;
import com.sunshine.yunji.content.shared.*;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
@RestController @RequestMapping("/api/v1/admin/analytics")
public class AnalyticsController {
 private final AnalyticsService s;public AnalyticsController(AnalyticsService s){this.s=s;}
 @GetMapping public ApiResponse<?> overview(){return ApiResponse.ok(s.overview());}
 public record Day(LocalDate date){}
 @PostMapping("/aggregate") public ApiResponse<?> aggregate(@RequestBody Day b){return ApiResponse.ok(s.aggregate(b.date));}
}
