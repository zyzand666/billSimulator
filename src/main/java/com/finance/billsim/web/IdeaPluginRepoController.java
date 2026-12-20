package com.finance.billsim.web;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * 仿真器内置 JetBrains 私有插件仓库端点（F-14）。
 *
 * <p><b>职责契约：</b>面向内网零外网依赖场景，对外暴露符合 JetBrains Custom Plugin Repository
 * 规范的 {@code /idea-plugin/updatePlugins.xml} 与插件压缩包下载端点；优先读取外部部署目录，
 * 若外部目录暂无发布包则自动回退到随 JAR 打包的类路径资源 {@code classpath:/idea-plugin/}。
 * <p><b>结构说明：</b>支持按语义化版本排序并动态拼装当前服务器访问基址，避免换内网 IP 手改 XML。
 * <p><b>关键不变量：</b>严格校验下载文件名白名单，禁止任何目录穿越路径访问。
 */
@RestController
@RequestMapping("/idea-plugin")
public class IdeaPluginRepoController {
    public static final String PLUGIN_ID = "com.finance.cpes.companion";
    private static final Pattern SAFE_ZIP_NAME = Pattern.compile("^[a-zA-Z0-9._-]+\\.zip$");
    private static final Pattern VERSION_FROM_ZIP = Pattern.compile(
        "^cpes-companion-([0-9]+\\.[0-9]+\\.[0-9]+(?:-[a-zA-Z0-9._-]+)?)\\.zip$"
    );

    private final Path externalRepoDir;

    /**
     * 构造私有插件仓库控制器。
     *
     * @param repoDir 外部插件发布包存放目录（默认 {@code ./idea-plugin-repo}）。
     */
    public IdeaPluginRepoController(
        @Value("${simulator.idea-plugin.repo-dir:./idea-plugin-repo}") String repoDir
    ) {
        this.externalRepoDir = Paths.get(repoDir).toAbsolutePath().normalize();
    }

    /**
     * 返回 JetBrains Custom Plugin Repository 标准的 {@code updatePlugins.xml}。
     *
     * @return UTF-8 XML 响应体。
     */
    @GetMapping(value = "/updatePlugins.xml", produces = "application/xml;charset=UTF-8")
    public ResponseEntity<String> updatePluginsXml() {
        String baseUrl = ServletUriComponentsBuilder.fromCurrentContextPath()
            .build()
            .toUriString();
        List<PluginArtifact> artifacts = discoverArtifacts();
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        xml.append("<plugins>\n");
        for (PluginArtifact artifact : artifacts) {
            String downloadUrl = baseUrl + "/idea-plugin/" + artifact.filename;
            xml.append("  <plugin id=\"").append(PLUGIN_ID)
                .append("\" url=\"").append(escapeXmlAttr(downloadUrl))
                .append("\" version=\"").append(escapeXmlAttr(artifact.version))
                .append("\">\n");
            xml.append("    <idea-version since-build=\"221\"/>\n");
            xml.append("    <name>CPES Companion</name>\n");
            xml.append("    <vendor>CPES Bill Simulator Team</vendor>\n");
            xml.append("    <description><![CDATA[")
                .append("CPES 票据业务仿真模拟器 IntelliJ IDEA 联调插件：支持码值/报文号/XML标签宽容行内中文翻译、")
                .append("行号旁小闪电样例与下行触发、无状态 XSD 与 191B 报头体检、Console/Debug 实时透视、")
                .append("双击 Shift 全局直查、一键渠道接入体检及共享环境变更防背刺广播。")
                .append("]]></description>\n");
            xml.append("    <change-notes><![CDATA[")
                .append("v").append(artifact.version)
                .append("：内网私有仓库托管分发，兼容 IDEA 2022.1 ~ 2026.x（业务工程可继续使用 JDK 1.8）。")
                .append("]]></change-notes>\n");
            xml.append("  </plugin>\n");
        }
        xml.append("</plugins>\n");
        return ResponseEntity.ok()
            .contentType(new MediaType("application", "xml", StandardCharsets.UTF_8))
            .body(xml.toString());
    }

    /**
     * 下载指定插件离线安装包。
     *
     * @param filename 插件压缩包文件名（如 {@code cpes-companion-1.0.0.zip}）。
     *
     * @return ZIP 字节流；文件名非法或不存在时返回 400 / 404。
     */
    @GetMapping("/{filename:.+\\.zip}")
    public ResponseEntity<Resource> downloadPlugin(@PathVariable("filename") String filename) {
        if (filename == null || !SAFE_ZIP_NAME.matcher(filename).matches()) {
            return ResponseEntity.badRequest().build();
        }
        Path candidate = externalRepoDir.resolve(filename).normalize();
        if (candidate.startsWith(externalRepoDir) && Files.isRegularFile(candidate)) {
            return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/zip"))
                .header(
                    HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=\"" + filename + "\""
                )
                .body(new FileSystemResource(candidate));
        }
        ClassPathResource bundled = new ClassPathResource("idea-plugin/" + filename);
        if (bundled.exists()) {
            return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/zip"))
                .header(
                    HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=\"" + filename + "\""
                )
                .body(bundled);
        }
        return ResponseEntity.notFound().build();
    }

    private List<PluginArtifact> discoverArtifacts() {
        List<PluginArtifact> list = new ArrayList<PluginArtifact>();
        if (Files.isDirectory(externalRepoDir)) {
            try (Stream<Path> stream = Files.list(externalRepoDir)) {
                stream.filter(Files::isRegularFile).forEach(path -> {
                    String name = path.getFileName().toString();
                    Matcher matcher = VERSION_FROM_ZIP.matcher(name);
                    if (matcher.matches()) {
                        list.add(new PluginArtifact(name, matcher.group(1)));
                    }
                });
            } catch (IOException ignored) {
                // 忽略外部目录扫描异常，继续尝试类路径回退。
            }
        }
        if (list.isEmpty()) {
            ClassPathResource manifest = new ClassPathResource("idea-plugin/latest.properties");
            if (manifest.exists()) {
                Properties props = new Properties();
                try (InputStream input = manifest.getInputStream()) {
                    props.load(input);
                    String version = props.getProperty("version", "").trim();
                    String filename = props.getProperty("filename", "").trim();
                    if (!version.isEmpty() && !filename.isEmpty()
                        && new ClassPathResource("idea-plugin/" + filename).exists()) {
                        list.add(new PluginArtifact(filename, version));
                    }
                } catch (IOException ignored) {
                    // 忽略损坏的清单文件。
                }
            }
        }
        list.sort(Comparator.comparing((PluginArtifact a) -> a.version).reversed());
        return list;
    }

    private String escapeXmlAttr(String value) {
        return value.replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;");
    }

    private static final class PluginArtifact {
        private final String filename;
        private final String version;

        private PluginArtifact(String filename, String version) {
            this.filename = filename;
            this.version = version;
        }
    }
}
