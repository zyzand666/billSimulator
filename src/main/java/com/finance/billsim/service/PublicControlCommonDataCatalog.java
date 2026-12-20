package com.finance.billsim.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * 公共控制数据类别和数据代码目录。
 *
 * <p><b>职责契约：</b>数据边界：本类只加载打包在类路径中的《附录2 基础数据清单》派生 JSON，
 * 向页面提供可选的数据类别、代码、类型和示例值，不修改清单或生成报文。
 * <p><b>结构说明：</b>数据源为 {@code public-control/common-data.json}；首次访问时读取并缓存，
 * JSON 中的类型已过滤为 CCM.002 XSD 支持的 CT00—CT04。
 * <p><b>关键不变量：</b>资源缺失或 JSON 格式错误时启动后首次访问必须失败，不能静默返回空目录。
 */
@Component
public class PublicControlCommonDataCatalog {
    private static final String RESOURCE = "public-control/common-data.json";

    private final ObjectMapper objectMapper;
    private volatile List<PublicControlCommonDataClass> cachedClasses;

    /**
     * 构造公共数据目录并保存 JSON 映射器。
     *
     * <p>实现要点：只保存 ObjectMapper，不在构造阶段读取类路径资源，避免启动顺序影响。
     *
     * @param objectMapper Spring Boot 提供的 JSON 映射器。
     */
    public PublicControlCommonDataCatalog(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 返回公共数据类别目录。
     *
     * <p>实现要点：首次调用时从类路径读取 JSON 并缓存；后续调用直接返回同一不可变视图。
     * 读取失败时抛出 IllegalStateException，由上层接口返回 500，而不是向页面提供空下拉。
     *
     * @return 返回按类别代码排序的公共数据类别列表。
     */
    public List<PublicControlCommonDataClass> classes() {
        List<PublicControlCommonDataClass> current = cachedClasses;
        if (current == null) {
            synchronized (this) {
                current = cachedClasses;
                if (current == null) {
                    current = Collections.unmodifiableList(load());
                    cachedClasses = current;
                }
            }
        }
        return current;
    }

    /**
     * 按公共数据类别和公共数据代码查找附录2中的目录项；未收录的新代码返回 null。
     *
     * @param dataClass 公共数据类别代码（CmonDtClss）。
     * @param dataCode 公共数据代码（CmonDtCd）。
     *
     * @return 命中时返回目录项，否则返回 null。
     */
    public PublicControlCommonDataItem findItem(String dataClass, String dataCode) {
        if (dataClass == null || dataCode == null) {
            return null;
        }
        for (PublicControlCommonDataClass group : classes()) {
            if (!dataClass.equals(group.getDataClass()) || group.getItems() == null) {
                continue;
            }
            for (PublicControlCommonDataItem item : group.getItems()) {
                if (dataCode.equals(item.getDataCode())) {
                    return item;
                }
            }
        }
        return null;
    }

    /**
     * 从类路径读取并反序列化公共数据目录 JSON。
     *
     * <p>实现要点：使用 ClassPathResource 保证打包 JAR 内可读取；读取失败、IO 异常或
     * JSON 结构不匹配都转换为 IllegalStateException，并保留原始异常作为 cause。
     *
     * @return 返回反序列化后的公共数据类别列表。
     */
    private List<PublicControlCommonDataClass> load() {
        try (InputStream input = new ClassPathResource(RESOURCE).getInputStream()) {
            return objectMapper.readValue(
                input,
                new TypeReference<List<PublicControlCommonDataClass>>() { }
            );
        } catch (IOException exception) {
            throw new IllegalStateException(
                "加载公共控制基础数据目录失败：" + RESOURCE,
                exception
            );
        }
    }
}
