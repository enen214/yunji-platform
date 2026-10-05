package com.sunshine.yunji.content.resource.api;
import com.sunshine.yunji.content.resource.application.ResourceService;
import com.sunshine.yunji.content.shared.*;
import org.springframework.web.bind.annotation.*;
@RestController
public class ResourceController {
 private final ResourceService s;public ResourceController(ResourceService s){this.s=s;}
 @GetMapping("/api/v1/resources/subjects") public ApiResponse<?> subjects(){return ApiResponse.ok(s.subjects());}
 @GetMapping("/api/v1/resources/dimensions") public ApiResponse<?> dimensions(){return ApiResponse.ok(s.dimensions());}
 @GetMapping("/api/v1/resources/packages") public ApiResponse<?> packages(){return ApiResponse.ok(s.packages(false));}
 @GetMapping("/api/v1/resources/packages/{id}") public ApiResponse<?> resource(@PathVariable long id){return ApiResponse.ok(s.resource(id,false));}
 @GetMapping("/api/v1/resources/exams") public ApiResponse<?> exams(){return ApiResponse.ok(s.exams());}
 @GetMapping("/api/v1/resources/artifacts") public ApiResponse<?> artifacts(){return ApiResponse.ok(s.artifacts(false));}
 @GetMapping("/api/v1/resources/artifacts/{id}") public ApiResponse<?> artifact(@PathVariable long id){return ApiResponse.ok(s.artifact(id,false));}
 @PostMapping("/api/v1/admin/resources/subjects") public ApiResponse<?> subject(@RequestBody ResourceService.Subject b){return ApiResponse.ok(s.subject(b));}
 @GetMapping("/api/v1/admin/resources/subjects") public ApiResponse<?> adminSubjects(){return ApiResponse.ok(s.adminSubjects());}
 @PutMapping("/api/v1/admin/resources/subjects/{id}") public ApiResponse<?> editSubject(@PathVariable long id,@RequestBody ResourceService.SubjectUpdate b){return ApiResponse.ok(s.subject(id,b));}
 @PostMapping("/api/v1/admin/resources/dimensions") public ApiResponse<?> dimension(@RequestBody ResourceService.Dimension b){return ApiResponse.ok(s.dimension(b));}
 @GetMapping("/api/v1/admin/resources/dimensions") public ApiResponse<?> adminDimensions(){return ApiResponse.ok(s.adminDimensions());}
 @PutMapping("/api/v1/admin/resources/dimensions/{id}") public ApiResponse<?> editDimension(@PathVariable long id,@RequestBody ResourceService.DimensionUpdate b){return ApiResponse.ok(s.dimension(id,b));}
 @GetMapping("/api/v1/admin/resources/packages") public ApiResponse<?> adminPackages(){return ApiResponse.ok(s.packages(true));}
 @GetMapping("/api/v1/admin/resources/packages/{id}") public ApiResponse<?> adminResource(@PathVariable long id){return ApiResponse.ok(s.resource(id,true));}
 @PostMapping("/api/v1/admin/resources/packages") public ApiResponse<?> create(@RequestBody ResourceService.Resource b){return ApiResponse.ok(s.resource(null,b));}
 @PutMapping("/api/v1/admin/resources/packages/{id}") public ApiResponse<?> edit(@PathVariable long id,@RequestBody ResourceService.Resource b){return ApiResponse.ok(s.resource(id,b));}
 @PostMapping("/api/v1/admin/resources/exams") public ApiResponse<?> exam(@RequestBody ResourceService.Exam b){return ApiResponse.ok(s.exam(b));}
 @GetMapping("/api/v1/admin/resources/exams") public ApiResponse<?> adminExams(){return ApiResponse.ok(s.exams(true));}
 @PutMapping("/api/v1/admin/resources/exams/{id}") public ApiResponse<?> editExam(@PathVariable long id,@RequestBody ResourceService.ExamUpdate b){return ApiResponse.ok(s.exam(id,b));}
 @GetMapping("/api/v1/admin/resources/artifacts") public ApiResponse<?> adminArtifacts(){return ApiResponse.ok(s.artifacts(true));}
 @GetMapping("/api/v1/admin/resources/artifacts/{id}") public ApiResponse<?> adminArtifact(@PathVariable long id){return ApiResponse.ok(s.artifact(id,true));}
 @PostMapping("/api/v1/admin/resources/artifacts") public ApiResponse<?> createArtifact(@RequestBody ResourceService.Artifact b){return ApiResponse.ok(s.artifact(b));}
 @PutMapping("/api/v1/admin/resources/artifacts/{id}") public ApiResponse<?> editArtifact(@PathVariable long id,@RequestBody ResourceService.ArtifactUpdate b){return ApiResponse.ok(s.artifact(id,b));}
 @PostMapping("/api/v1/admin/resources/artifacts/{id}/versions") public ApiResponse<?> release(@PathVariable long id,@RequestBody ResourceService.Release b){return ApiResponse.ok(s.release(id,b));}
 @DeleteMapping("/api/v1/admin/resources/{kind:subjects|dimensions|packages|exams|artifacts}/{id}") public ApiResponse<?> withdraw(@PathVariable String kind,@PathVariable long id,@RequestParam int expectedVersion){s.withdraw(kind,id,expectedVersion);return ApiResponse.ok(java.util.Map.of());}
}
