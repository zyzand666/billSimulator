package com.finance.billsim.web;

import com.finance.billsim.service.DomainWatermarkService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 全站多业务域轻量水位线探针接口（纯内存读取，零数据库访问）。
 */
@RestController
@RequestMapping("/api/system")
public class SystemWatermarkController {
    private final DomainWatermarkService watermarkService;

    public SystemWatermarkController(DomainWatermarkService watermarkService) {
        this.watermarkService = watermarkService;
    }

    /** 返回指定业务域的当前水位线版本号集合。 */
    @GetMapping("/watermarks")
    public Map<String, Object> watermarks(
        @RequestParam(name = "domains", required = false) String domains
    ) {
        List<String> requested = new ArrayList<String>();
        if (domains != null && !domains.trim().isEmpty()) {
            for (String part : domains.split(",")) {
                if (part != null && !part.trim().isEmpty()) {
                    requested.add(part.trim());
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("versions", watermarkService.snapshot(requested));
        out.put("serverTimeMs", System.currentTimeMillis());
        return out;
    }
}
