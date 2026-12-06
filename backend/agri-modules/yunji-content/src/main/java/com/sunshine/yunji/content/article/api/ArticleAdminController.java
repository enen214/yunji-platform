package com.sunshine.yunji.content.article.api;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunshine.yunji.content.article.application.ArticleCommands;
import com.sunshine.yunji.content.article.domain.GuideLayoutCanonicalizer;
import com.sunshine.yunji.content.article.domain.GuideLayoutValidator;
import com.sunshine.yunji.content.article.domain.GuidePdfWriter;
import com.sunshine.yunji.content.article.domain.GuidePlanRenderer;
import com.sunshine.yunji.content.article.domain.GuideStyleCompiler;
import com.sunshine.yunji.content.identity.application.Actors;
import com.sunshine.yunji.content.shared.*;
import jakarta.validation.Valid;
import com.sunshine.yunji.content.shared.contract.*;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController @org.springframework.validation.annotation.Validated @RequestMapping("/api/v1/admin/articles")
public class ArticleAdminController {
    private static final ObjectMapper JSON=new ObjectMapper();
    private final ArticleCommands service;
    private final Actors actors;
    public ArticleAdminController(ArticleCommands service,Actors actors){this.service=service;this.actors=actors;}
    public record Editor(String id,String title,String summary,String contentType,String status,String richText,
        String originalText,String sourceName,String sourceUrl,String effectiveFrom,String effectiveTo,
        boolean pinned,int contentWeight,int hotWeight,String hotUntil,String lifespan,boolean urgent,
        boolean pushEnabled,int lockVersion,String relationSnapshot,String publishedAt,String replacedByArticleId,
        String guideLayout,String guideLayoutDraft,String carrierType) {}
    public record State(@jakarta.validation.constraints.Min(0) int expectedVersion,@jakarta.validation.constraints.NotBlank String action) {}
    public record GuideLayoutSave(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=2000000) String layout,@jakarta.validation.constraints.Min(0) int expectedVersion) {}
    /** 发布：layout 可空，空则用已保存的草稿。 */
    public record GuidePublish(@jakarta.validation.constraints.Size(max=2000000) String layout,@jakarta.validation.constraints.Min(0) int expectedVersion,@jakarta.validation.constraints.Size(max=500) String changeSummary) {}
    /**
     * @param shape 可选。填 "dedupe" 时预览强制用去重形状（planVersion=2）编译一次，
     *              用于在真实文档上演练；发布不受影响。留空按系统默认。
     */
    public record GuideLayoutProbe(@jakarta.validation.constraints.Size(max=2000000) String layout,String shape) {}
    /** B6 导出：format 只收 png|pdf；scale 缺省 2，夹到 1~3。 */
    public record GuideExport(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=2000000) String layout,@jakarta.validation.constraints.NotBlank String format,Double scale) {}
    public record Replacement(@jakarta.validation.constraints.Positive long newArticleId) {}
    public record Candidate(String id,String oldArticleId,String newArticleId,String oldTitle,String newTitle,String status,String createdAt) {}
    public record Page(java.util.List<Editor> items,long total,int page,int size) {}
    @GetMapping public ApiResponse<java.util.List<Editor>> list(){return ApiResponse.ok(ViewMapper.list(service.list(),Editor.class));}
    @GetMapping("/page") public ApiResponse<Page> page(@RequestParam(defaultValue="1") @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(1000000) int page,@RequestParam(defaultValue="20") @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(100) int size,@RequestParam(defaultValue="") @jakarta.validation.constraints.Size(max=100) String q){
        var result=service.page(page,size,q);return ApiResponse.ok(new Page(ViewMapper.list((java.util.List<java.util.Map<String,Object>>)result.get("items"),Editor.class),Db.number(result.get("total")),page,size));
    }
    @GetMapping("/{id}") public ApiResponse<Editor> detail(@PathVariable long id){return ApiResponse.ok(ViewMapper.of(service.detail(id),Editor.class));}
    @PostMapping public ApiResponse<Editor> create(@Valid @RequestBody ArticleCommands.Draft body){return ApiResponse.ok(ViewMapper.of(service.create(body),Editor.class));}
    @PutMapping("/{id}") public ApiResponse<Editor> edit(@PathVariable long id,@Valid @RequestBody ArticleCommands.Draft body){return ApiResponse.ok(ViewMapper.of(service.edit(id,body),Editor.class));}
    @PostMapping("/{id}/state") public ApiResponse<Void> state(@PathVariable long id,@Valid @RequestBody State body){service.state(id,body.expectedVersion(),body.action());return ApiResponse.ok(null);}
    /** 保存草稿：只写草稿区，线上内容不变（方案 §1.4 saveDraft）。 */
    @PutMapping("/{id}/guide-layout") public ApiResponse<Editor> saveGuideDraft(@PathVariable long id,@Valid @RequestBody GuideLayoutSave body){return ApiResponse.ok(ViewMapper.of(service.saveGuideDraft(id,body.layout(),body.expectedVersion()),Editor.class));}
    /** 发布：校验 → 切句固化 → 编译 → 上线（方案 §1.4 publish）。 */
    @PostMapping("/{id}/guide-layout/publish") public ApiResponse<Editor> publishGuideLayout(@PathVariable long id,@Valid @RequestBody GuidePublish body){return ApiResponse.ok(ViewMapper.of(service.publishGuideLayout(id,body.layout(),body.expectedVersion(),body.changeSummary()),Editor.class));}
    /** 编辑器实时校验：只读，不落库，阻断项与警告项一起返回。 */
    @PostMapping("/guide-layout/validate") public ApiResponse<com.sunshine.yunji.content.article.domain.GuideLayoutValidator.Result> validateGuideLayout(@Valid @RequestBody GuideLayoutProbe body){return ApiResponse.ok(com.sunshine.yunji.content.article.domain.GuideLayoutValidator.validate(body.layout()));}
    /** 规则清单：发布前到底多少条、哪些是阻断，直接读这里，不靠口头估计。 */
    @GetMapping("/guide-layout/rules") public ApiResponse<java.util.Map<String,Object>> guideRules(){
        var blocking=com.sunshine.yunji.content.article.domain.GuideLayoutValidator.RULES.stream().filter(r->"BLOCKING".equals(r.level())).toList();
        var warnings=com.sunshine.yunji.content.article.domain.GuideLayoutValidator.RULES.stream().filter(r->"WARNING".equals(r.level())).toList();
        return ApiResponse.ok(java.util.Map.of("rules",com.sunshine.yunji.content.article.domain.GuideLayoutValidator.RULES,"total",com.sunshine.yunji.content.article.domain.GuideLayoutValidator.ruleCount(),"blocking",blocking.size(),"warning",warnings.size()));
    }
    /** 按标点切句（只读）：给编辑器「按标点重切」用，不落库。 */
    @PostMapping("/guide-layout/split") public ApiResponse<java.util.Map<String,Object>> splitGuideLayout(@Valid @RequestBody GuideLayoutProbe body){
        var result=com.sunshine.yunji.content.article.domain.GuideSentenceSplitter.split(body.layout()==null?"":body.layout());
        return ApiResponse.ok(java.util.Map.of("layout",result.layout(),"before",result.before(),"after",result.after(),"split",result.split()));
    }
    /** 预览通道：返回规范化文档 + 编译后的 StylePlan，只读、不脏化指纹；管理端画布与预览都吃这份产物。 */
    @PostMapping("/guide-layout/preview") public ApiResponse<java.util.Map<String,Object>> previewGuideLayout(@Valid @RequestBody GuideLayoutProbe body){return ApiResponse.ok(service.previewGuideLayout(body.layout(),"dedupe".equalsIgnoreCase(body.shape())));}
    /**
     * B6 导出：canonicalize → 校验（有阻断直接 422，不导出一张空图）→ compile → 渲染长图 → 裸二进制。
     * 不走 ApiResponse 包装：成功是 image/png 或 application/pdf，失败是 422 的 JSON（前端读 msg）。
     */
    @PostMapping("/guide-layout/export") public ResponseEntity<byte[]> exportGuideLayout(@Valid @RequestBody GuideExport body){
        actors.staff();
        String format=body.format()==null?"":body.format().trim().toLowerCase(java.util.Locale.ROOT);
        BusinessException.require("png".equals(format)||"pdf".equals(format),422,"导出格式只支持 png 或 pdf");
        double scale=body.scale()==null?2:Math.min(3,Math.max(1,body.scale()));
        String canonical=GuideLayoutCanonicalizer.canonicalize(body.layout());
        var check=GuideLayoutValidator.validate(canonical);
        if(!check.ok()){var first=check.blocking().get(0);throw new BusinessException(422,"["+first.rule()+"] "+first.message());}
        JsonNode plan=GuideStyleCompiler.compile(canonical);
        var image=GuidePlanRenderer.render(plan,sentenceTexts(canonical),scale);
        boolean pdf="pdf".equals(format);
        byte[] bytes;
        try{
            bytes=pdf?GuidePdfWriter.write(image):png(image);
        }catch(java.io.IOException e){
            throw new BusinessException(500,"生成导出文件失败");
        }
        String filename="guide-"+System.currentTimeMillis()+(pdf?".pdf":".png");
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_TYPE,pdf?"application/pdf":"image/png")
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+filename+"\"")
            .body(bytes);
    }
    /** sid → 句子文本：渲染要按 plan 里的 sids 逐句取字，句子表在文档里。 */
    private static java.util.Map<String,String> sentenceTexts(String canonical){
        var out=new java.util.LinkedHashMap<String,String>();
        try{
            for(JsonNode s:JSON.readTree(canonical).path("sentences")){
                String id=s.path("id").asText("");
                if(!id.isEmpty())out.put(id,s.path("text").asText(""));
            }
        }catch(Exception e){
            throw new BusinessException(422,"攻略排版文档不是合法 JSON");
        }
        return out;
    }
    private static byte[] png(java.awt.image.BufferedImage image) throws java.io.IOException{
        var out=new java.io.ByteArrayOutputStream();
        if(!javax.imageio.ImageIO.write(image,"png",out))throw new java.io.IOException("没有 PNG 编码器");
        return out.toByteArray();
    }
    @PostMapping("/{id}/replacement") public ApiResponse<Void> replace(@PathVariable long id,@Valid @RequestBody Replacement body){service.replace(id,body.newArticleId());return ApiResponse.ok(null);}
    @GetMapping("/reminder-counts") public ApiResponse<java.util.Map<Long,Long>> reminderCounts(){return ApiResponse.ok(service.reminderCounts());}
    @GetMapping("/replacement-candidates") public ApiResponse<java.util.List<Candidate>> candidates(){return ApiResponse.ok(ViewMapper.list(service.candidates(),Candidate.class));}
    @PostMapping("/replacement-candidates/{id}/ignore") public ApiResponse<Void> ignore(@PathVariable long id){service.ignore(id);return ApiResponse.ok(null);}
}
