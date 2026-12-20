package com.finance.billsim.web;

import com.finance.billsim.domain.FileArtifactRecord;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.service.FileGenerationService;
import com.finance.billsim.service.FileQueryService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 面向对接票据系统的只读文件拉取接口。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只暴露“按业务日期查询可用文件”和“按文件任务下载”两个只读动作，
 * 不生成文件、不修改票据状态，也不暴露管理端的导入、重跑和对账操作。
 * <p><b>结构说明：</b>核心协作者为 `FileQueryService` 和 `FileGenerationService`；列表只返回
 * `AVAILABLE` 状态的产物，下载复用管理端同一套摘要校验和 `DOWNLOAD` 审计记录。
 * <p><b>关键不变量：</b>不可用文件不得出现在列表或下载；文件字节、文件名和 SHA-256 必须与
 * `sim_file_artifact` 一致；接口不返回数据库连接、账号或密码。
 */
@RestController
@RequestMapping("/api/external/files")
public class ExternalFileController {
    private static final int MAX_FILES = 500;

    private final FileQueryService queryService;
    private final FileGenerationService generationService;

    /**
     * 构造外部文件拉取接口并保存查询、下载协作者。
     *
     * <p>实现要点：只注入文件查询和生成服务，不接触报文、票据状态或对账写操作。
     *
     * @param queryService 文件任务查询服务。
     * @param generationService 文件下载和传输审计服务。
     */
    public ExternalFileController(
        FileQueryService queryService,
        FileGenerationService generationService
    ) {
        this.queryService = queryService;
        this.generationService = generationService;
    }

    /**
     * 查询指定业务日期下可下载的文件清单。
     *
     * <p>实现要点：复用管理端分页查询，只保留 `AVAILABLE` 且已生成产物的文件；返回最小字段集，
     * 并给出相对下载地址，调用方拿 `id` 调下载接口即可。
     *
     * @param businessDate 业务日期，格式 `yyyy-MM-dd`。
     * @param fileType 可选文件类型；为空时返回当天全部可用文件。
     *
     * @return 包含 `businessDate`、`total` 和 `files` 的清单。
     */
    @GetMapping
    public Map<String, Object> list(
        @RequestParam(name = "businessDate")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
        @RequestParam(name = "fileType", defaultValue = "") String fileType
    ) {
        Map<String, Object> page = queryService.pageFiles(
            0,
            MAX_FILES,
            businessDate,
            fileType,
            "AVAILABLE"
        );
        List<Map<String, Object>> files = new ArrayList<Map<String, Object>>();
        Object items = page.get("items");
        if (items instanceof List) {
            for (Object item : (List<?>) items) {
                if (!(item instanceof FileJobRecord)) {
                    continue;
                }
                FileJobRecord job = (FileJobRecord) item;
                if (job.getArtifactId() == null
                    || !"AVAILABLE".equals(job.getArtifactStatus())) {
                    continue;
                }
                Map<String, Object> file = new LinkedHashMap<String, Object>();
                file.put("id", job.getId());
                file.put("fileType", job.getFileType());
                file.put("fileName", job.getFileName());
                file.put("businessDate", job.getBusinessDate());
                file.put("sequenceNo", job.getSequenceNo());
                file.put("byteSize", job.getByteSize());
                file.put("recordCount", job.getRecordCount());
                file.put("contentSha256", job.getContentSha256());
                file.put("generatedAt", job.getGeneratedAt());
                file.put(
                    "downloadUrl",
                    "/api/external/files/" + job.getId() + "/download"
                );
                files.add(file);
            }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("businessDate", businessDate);
        result.put("total", files.size());
        result.put("files", files);
        return result;
    }

    /**
     * 下载指定文件任务对应的文件字节。
     *
     * <p>实现要点：复用 `FileGenerationService.download` 的可用性检查和 `DOWNLOAD` 审计记录；
     * 文件名按 UTF-8 写入 `Content-Disposition`，零字节文件（如 `_SUC.chk`）返回空响应体。
     *
     * @param id 文件任务主键，来自清单接口的 `id` 字段。
     * @param targetParticipant 下载方标识，仅用于审计；默认 `EXTERNAL`。
     *
     * @return 文件字节响应。
     */
    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(
        @PathVariable("id") Long id,
        @RequestParam(name = "targetParticipant", defaultValue = "EXTERNAL")
        String targetParticipant
    ) {
        FileArtifactRecord artifact = generationService.download(id, targetParticipant);
        byte[] content = artifact.getContent() == null
            ? new byte[0]
            : artifact.getContent();
        ContentDisposition disposition = ContentDisposition.attachment()
            .filename(artifact.getFileName(), StandardCharsets.UTF_8)
            .build();
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .contentLength(content.length)
            .body(content);
    }
}
