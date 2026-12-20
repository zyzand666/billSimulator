package com.finance.billsim.service;

import com.finance.billsim.domain.FileArtifactRecord;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.persistence.mapper.FileMapper;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 日终批量文件内容的只读预览服务。
 *
 * <p><b>职责契约：</b>业务边界：本类只读取已持久化的文件产物并转换成可展示的文本视图，
 * 不生成、不下载、不传输文件，也不修改任务、产物或传输记录。
 * <p><b>结构说明：</b>核心协作者为 `fileMapper`；主要入口为 `preview`，
 * 内部按 TAR 内文件、UTF-8/GB18030 文本、空文件和二进制内容分类，并对内容做字节与行数截断。
 * <p><b>关键不变量：</b>预览不得返回超过上限的正文；原始字节只能通过下载接口获取；
 * 文件产物不存在时返回不可用状态而不是抛出异常，任务本身不存在时返回空结果供 HTTP 层映射 404。
 */
@Service
public class FilePreviewService {
    static final int MAX_PREVIEW_BYTES = 256 * 1024;
    static final int MAX_PREVIEW_LINES = 2000;
    private static final Charset GB18030 = Charset.forName("GB18030");
    private static final char FIELD_SEPARATOR = '\u001b';

    private final FileMapper fileMapper;

    /**
     * 构造 `FilePreviewService` 并保存运行期协作者。
     *
     * <p>实现要点：按依赖倒置原则接收文件持久化接口，构造器不执行数据库或网络副作用。
     *
     * @param fileMapper file持久化接口，用于读取文件任务和产物内容。
     */
    public FilePreviewService(FileMapper fileMapper) {
        this.fileMapper = fileMapper;
    }

    /**
     * 读取指定文件任务产物的只读预览视图。
     *
     * <p>实现要点：按任务读取产物，TAR 文件先解出首个内文件；文本按 UTF-8、GB18030 顺序严格解码，
     * 将不可见 ESC 字段分隔符显示为竖线，并在超过字节或行数上限时截断；二进制和空产物返回明确提示。
     *
     * @param jobId 文件任务主键。
     * @return 预览字段映射；任务不存在时返回空映射，调用方据此返回 404。
     */
    public Map<String, Object> preview(Long jobId) {
        FileJobRecord job = fileMapper.findJobById(jobId);
        if (job == null) {
            return new LinkedHashMap<String, Object>();
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("jobId", job.getId());
        result.put("fileType", job.getFileType());
        result.put("fileName", job.getFileName());
        result.put("runMode", job.getRunMode());
        result.put("available", false);
        if (job.getArtifactId() == null) {
            result.put("contentType", "NONE");
            result.put("message", "该任务尚未生成文件产物。");
            return result;
        }
        FileArtifactRecord artifact = fileMapper.findArtifactById(job.getArtifactId());
        if (artifact == null) {
            result.put("contentType", "NONE");
            result.put("message", "该任务的文件产物不存在或已被清理。");
            return result;
        }
        byte[] raw = artifact.getContent() == null ? new byte[0] : artifact.getContent();
        result.put("available", true);
        result.put("byteSize", artifact.getByteSize());
        result.put("recordCount", artifact.getRecordCount());
        result.put("contentSha256", artifact.getContentSha256());
        result.put("storageKind", artifact.getStorageKind());

        byte[] body = raw;
        if (isTarContainer(job, artifact)) {
            Map<String, Object> entry = readTarEntry(raw);
            if (entry == null) {
                result.put("contentType", "BINARY");
                result.put("message", "TAR 容器无法解析，请下载后查看原始文件。");
                return result;
            }
            body = (byte[]) entry.get("content");
            result.put("container", "TAR");
            result.put("innerFileName", entry.get("name"));
        }
        if (body.length == 0) {
            result.put("contentType", "EMPTY");
            result.put("content", "");
            result.put("lineCount", 0);
            result.put("truncated", false);
            result.put("message", "空文件，无正文。");
            return result;
        }
        int previewBytes = Math.min(body.length, MAX_PREVIEW_BYTES);
        Map<String, Object> decoded = decodeText(body, previewBytes);
        if (decoded == null) {
            result.put("contentType", "BINARY");
            result.put("message", "二进制内容无法直接预览，请下载后查看原始文件。");
            return result;
        }
        String text = (String) decoded.get("text");
        boolean truncated = body.length > previewBytes;
        if (truncated) {
            int lastBreak = Math.max(text.lastIndexOf('\n'), text.lastIndexOf('\r'));
            if (lastBreak >= 0) {
                text = text.substring(0, lastBreak + 1);
            }
        }
        String[] lines = text.split("\r\n|\n|\r", -1);
        int lineCount = lines.length;
        if (lineCount > 0 && lines[lineCount - 1].isEmpty()) {
            lineCount--;
        }
        if (lineCount > MAX_PREVIEW_LINES) {
            StringBuilder limited = new StringBuilder();
            for (int index = 0; index < MAX_PREVIEW_LINES; index++) {
                if (index > 0) {
                    limited.append('\n');
                }
                limited.append(lines[index]);
            }
            text = limited.toString();
            lineCount = MAX_PREVIEW_LINES;
            truncated = true;
        }
        result.put("contentType", "TEXT");
        result.put("encoding", decoded.get("encoding"));
        result.put("content", text);
        result.put("lineCount", lineCount);
        result.put("truncated", truncated);
        result.put("fieldSeparatorReplaced", decoded.get("fieldSeparatorReplaced"));
        result.put("previewLimitBytes", MAX_PREVIEW_BYTES);
        result.put("previewLimitLines", MAX_PREVIEW_LINES);
        return result;
    }

    /**
     * 判断文件产物是否按简单 TAR 容器保存。
     *
     * <p>实现要点：优先按文件名扩展名识别，其次按已注册的 TAR 类文件类型兜底，避免导入文件改名后误判。
     *
     * @param job 文件任务记录。
     * @param artifact file产物记录。
     * @return 需要先解出内文件时返回 true。
     */
    private boolean isTarContainer(FileJobRecord job, FileArtifactRecord artifact) {
        String fileName = artifact.getFileName() != null
            ? artifact.getFileName()
            : job.getFileName();
        if (fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".tar")) {
            return true;
        }
        String fileType = job.getFileType();
        return "SETTLED_BILL".equals(fileType)
            || "PROMPT_PAYMENT_UNPAID".equals(fileType)
            || "ACCEPTED_MATURITY_HISTORY".equals(fileType);
    }

    /**
     * 读取简单 TAR 容器中的首个内文件。
     *
     * <p>实现要点：按 TAR 定长头部的八进制长度字段截取正文，头部不完整或长度越界时返回空，
     * 不尝试处理多文件、长文件名扩展或压缩容器。
     *
     * @param content TAR 原始字节。
     * @return 含 `name` 和 `content` 的映射；无法解析时返回 null。
     */
    private Map<String, Object> readTarEntry(byte[] content) {
        if (content.length < 512) {
            return null;
        }
        String sizeText = new String(content, 124, 12, StandardCharsets.US_ASCII)
            .replace("\0", "")
            .trim();
        int size;
        try {
            size = Integer.parseInt(sizeText, 8);
        } catch (NumberFormatException exception) {
            return null;
        }
        if (size < 0 || 512L + size > content.length) {
            return null;
        }
        String name = new String(content, 0, 100, StandardCharsets.UTF_8)
            .replace("\0", "")
            .trim();
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("name", name.isEmpty() ? null : name);
        entry.put("content", Arrays.copyOfRange(content, 512, 512 + size));
        return entry;
    }

    /**
     * 将文件正文解码为可展示文本。
     *
     * <p>实现要点：先排除含控制字节的二进制内容，再按 UTF-8、GB18030 严格解码；字节截断可能切断多字节字符，
     * 因此每个字符集最多回退三个字节重试；解码成功后把 ESC 字段分隔符替换为竖线并标记该展示转换。
     *
     * @param content 文件正文原始字节。
     * @param limit 本次允许解码的字节上限。
     * @return 含 `text`、`encoding` 和 `fieldSeparatorReplaced` 的映射；无法按文本解码时返回 null。
     */
    private Map<String, Object> decodeText(byte[] content, int limit) {
        if (looksBinary(content, limit)) {
            return null;
        }
        for (int trim = 0; trim < 4; trim++) {
            int length = limit - trim;
            if (length <= 0) {
                break;
            }
            String text = decode(content, length, StandardCharsets.UTF_8);
            if (text != null) {
                return textResult(text, "UTF-8");
            }
        }
        for (int trim = 0; trim < 4; trim++) {
            int length = limit - trim;
            if (length <= 0) {
                break;
            }
            String text = decode(content, length, GB18030);
            if (text != null) {
                return textResult(text, "GB18030");
            }
        }
        return null;
    }

    /**
     * 组装带展示转换标记的文本解码结果。
     *
     * <p>实现要点：把 ESC 字段分隔符替换成竖线，保留原始记录分隔符和其余字符，便于页面直接阅读。
     *
     * @param text 已解码文本。
     * @param encoding 实际使用的字符集名称。
     * @return 含 `text`、`encoding` 和 `fieldSeparatorReplaced` 的映射。
     */
    private Map<String, Object> textResult(String text, String encoding) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("encoding", encoding);
        result.put("fieldSeparatorReplaced", text.indexOf(FIELD_SEPARATOR) >= 0);
        result.put("text", text.replace(FIELD_SEPARATOR, '|'));
        return result;
    }

    /**
     * 按指定字符集严格解码一段字节。
     *
     * <p>实现要点：使用报告模式的解码器，遇到非法字节或不完整多字节字符时返回 null，由调用方决定重试或降级。
     *
     * @param content 文件正文原始字节。
     * @param length 本次解码的字节长度。
     * @param charset 目标字符集。
     * @return 解码文本；字节不合法时返回 null。
     */
    private String decode(byte[] content, int length, Charset charset) {
        CharsetDecoder decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(content, 0, length)).toString();
        } catch (CharacterCodingException exception) {
            return null;
        }
    }

    /**
     * 在解码前排除明显的二进制内容。
     *
     * <p>实现要点：抽样检查正文前 4096 字节，出现 NUL 或除制表、换行、回车、ESC 之外的控制字节即视为二进制。
     *
     * @param content 文件正文原始字节。
     * @param limit 本次允许检查的字节上限。
     * @return 判定为二进制时返回 true。
     */
    private boolean looksBinary(byte[] content, int limit) {
        int sample = Math.min(limit, 4096);
        for (int index = 0; index < sample; index++) {
            int value = content[index] & 0xFF;
            if (value == 0) {
                return true;
            }
            if (value < 0x20
                && value != 0x09
                && value != 0x0A
                && value != 0x0B
                && value != 0x0C
                && value != 0x0D
                && value != FIELD_SEPARATOR) {
                return true;
            }
        }
        return false;
    }
}
