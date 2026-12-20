package com.finance.billsim.web;

import com.finance.billsim.domain.FileArtifactRecord;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.domain.FileTransferRecord;
import com.finance.billsim.service.FileGenerationService;
import com.finance.billsim.service.FilePreviewService;
import com.finance.billsim.service.FileQueryService;
import com.finance.billsim.service.ReconciliationService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 日终批量文件生成、查询、下载、推送、重传和导入 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `FileAdminController`、`definitions`、`page`、`detail`、`content`、`generate`、`generateDailySet`、`retry`、`push`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api/files")
public class FileAdminController {
    private final FileGenerationService generationService;
    private final FileQueryService queryService;
    private final ReconciliationService reconciliationService;
    private final FilePreviewService previewService;

    /**
     * 构造 `FileAdminController` 并保存运行期协作者。注入内容包括：generation业务组件，用于完成对应的校验、编排或持久化、query业务组件，用于完成对应的校验、编排或持久化、reconciliation业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param generationService generation业务组件，用于完成对应的校验、编排或持久化。
     * @param queryService query业务组件，用于完成对应的校验、编排或持久化。
     * @param reconciliationService reconciliation业务组件，用于完成对应的校验、编排或持久化。
     * @param previewService 文件内容预览服务，用于把已持久化产物转换为只读文本视图。
     */
    public FileAdminController(
        FileGenerationService generationService,
        FileQueryService queryService,
        ReconciliationService reconciliationService,
        FilePreviewService previewService
    ) {
        this.generationService = generationService;
        this.queryService = queryService;
        this.reconciliationService = reconciliationService;
        this.previewService = previewService;
    }

    /**
     * 处理 `definitions` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回?结果列表；空集合表示查询成功但无匹配记录。
     */
    @GetMapping("/definitions")
    public List<?> definitions() {
        return generationService.definitions();
    }

    /**
     * 返回指定日终文件运行的业务日期、文件类型及关联的任务。
     *
     * <p>实现要点：委托只读文件服务查询，未找到可用运行时返回 404。
     *
     * @param id 日终文件运行号。
     * @return 日终文件清单，运行不存在或类型不匹配时返回 404。
     */
    @GetMapping("/day-end-runs/{id}")
    public ResponseEntity<Map<String, Object>> dayEndFiles(@PathVariable("id") Long id) {
        Map<String, Object> result = queryService.dayEndFiles(id);
        return result.isEmpty() ? ResponseEntity.notFound().build() : ResponseEntity.ok(result);
    }

    /**
     * 处理 `page` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param businessDate 业务日期业务日期。
     * @param fileType file类型代码。
     * @param jobStatus job状态码。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @GetMapping("/page")
    public Map<String, Object> page(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size,
        @RequestParam(name = "businessDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
        @RequestParam(name = "fileType", defaultValue = "") String fileType,
        @RequestParam(name = "jobStatus", defaultValue = "") String jobStatus
    ) {
        return queryService.pageFiles(page, size, businessDate, fileType, jobStatus);
    }

    /**
     * 处理 `detail` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回 `ResponseEntity<Map<String, Object>>` 类型的处理结果。
     */
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable("id") Long id) {
        Map<String, Object> detail = queryService.fileDetail(id);
        return detail.isEmpty()
            ? ResponseEntity.notFound().build()
            : ResponseEntity.ok(detail);
    }

    /**
     * 返回指定文件任务产物的只读内容预览。
     *
     * <p>实现要点：委托预览服务读取产物并按文本、TAR、空文件或二进制分类返回；任务不存在时返回 404，
     * 任务存在但尚未生成产物时返回 200 和不可用状态，供页面直接展示提示。
     *
     * @param id 文件任务主键。
     *
     * @return 文件内容预览；任务不存在时返回 404。
     */
    @GetMapping("/{id}/content")
    public ResponseEntity<Map<String, Object>> content(@PathVariable("id") Long id) {
        Map<String, Object> preview = previewService.preview(id);
        return preview.isEmpty()
            ? ResponseEntity.notFound().build()
            : ResponseEntity.ok(preview);
    }

    /**
     * 处理 `generate` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回读取、创建或更新后的 `FileJobRecord` 记录。
     */
    @PostMapping
    public FileJobRecord generate(@RequestBody FileGenerationRequest request) {
        if (request.getReason() == null || request.getReason().trim().isEmpty()) {
            throw new com.finance.billsim.service.BusinessValidationException(
                "FILE_REASON_REQUIRED",
                "文件生成原因不能为空"
            );
        }
        return generationService.generate(
            request.getFileType(),
            request.getBusinessDate(),
            "MANUAL",
            request.getReason().trim(),
            request.isForce()
        );
    }

    /**
     * 处理 `generateDailySet` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @PostMapping("/daily-set")
    public Map<String, Object> generateDailySet(
        @RequestBody FileGenerationRequest request
    ) {
        return generationService.generateDailySet(
            request.getBusinessDate(),
            request.getReason()
        );
    }

    /**
     * 处理 `retry` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `FileJobRecord` 记录。
     */
    @PostMapping("/{id}/retry")
    public FileJobRecord retry(
        @PathVariable("id") Long id,
        @RequestParam(name = "reason") String reason
    ) {
        return generationService.retry(id, reason);
    }

    /**
     * 处理 `push` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     * @param targetParticipant target参与者字符串值，具体格式由对应协议字段约束。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param simulateFailure 是否mulate失败的开关。
     *
     * @return 返回读取、创建或更新后的 `FileTransferRecord` 记录。
     */
    @PostMapping("/{id}/push")
    public FileTransferRecord push(
        @PathVariable("id") Long id,
        @RequestParam(name = "targetParticipant") String targetParticipant,
        @RequestParam(name = "reason") String reason,
        @RequestParam(name = "simulateFailure", defaultValue = "false")
        boolean simulateFailure
    ) {
        return generationService.transmit(
            id,
            targetParticipant,
            "PUSH",
            reason,
            simulateFailure
        );
    }

    /**
     * 处理 `retransmit` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     * @param targetParticipant target参与者字符串值，具体格式由对应协议字段约束。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param simulateFailure 是否mulate失败的开关。
     *
     * @return 返回读取、创建或更新后的 `FileTransferRecord` 记录。
     */
    @PostMapping("/{id}/retransmit")
    public FileTransferRecord retransmit(
        @PathVariable("id") Long id,
        @RequestParam(name = "targetParticipant") String targetParticipant,
        @RequestParam(name = "reason") String reason,
        @RequestParam(name = "simulateFailure", defaultValue = "false")
        boolean simulateFailure
    ) {
        return generationService.transmit(
            id,
            targetParticipant,
            "RETRY",
            reason,
            simulateFailure
        );
    }

    /**
     * 处理 `download` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     * @param targetParticipant target参与者字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回 `ResponseEntity<byte[]>` 类型的处理结果。
     */
    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(
        @PathVariable("id") Long id,
        @RequestParam(name = "targetParticipant", defaultValue = "")
        String targetParticipant
    ) {
        FileArtifactRecord artifact = generationService.download(id, targetParticipant);
        ContentDisposition disposition = ContentDisposition.attachment()
            .filename(artifact.getFileName(), StandardCharsets.UTF_8)
            .build();
        // DM8 会把零长度 BLOB 存成 NULL；空文件（如 _SUC.chk）按零字节下载。
        byte[] content = artifact.getContent() == null
            ? new byte[0]
            : artifact.getContent();
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .contentLength(content.length)
            .body(content);
    }

    /**
     * 处理 `importFile` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param businessDate 业务日期业务日期。
     * @param fileType file类型代码。
     * @param file file对象，类型为 `MultipartFile`，作为“importFile”处理的输入。
     *
     * @return 返回 `Object` 类型的处理结果。
     */
    @PostMapping(path = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Object importFile(
        @RequestParam("businessDate")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
        @RequestParam(name = "fileType", defaultValue = "MESSAGE_RECONCILIATION")
        String fileType,
        @RequestPart("file") MultipartFile file
    ) throws java.io.IOException {
        return reconciliationService.importFile(
            fileType,
            businessDate,
            file.getOriginalFilename(),
            file.getBytes()
        );
    }
}
