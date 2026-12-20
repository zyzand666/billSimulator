package com.finance.billsim.web;

import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
import com.finance.billsim.service.RecourseLiabilityMapService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供追索台账、责任链、再追索及单票追索权连带责任地图只读查询。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 {@code /api/recourses}（追索台账）与 {@code /api/bills/{billId}/recourse-map}（追索权连带责任地图）；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api")
public class RecourseAdminController {
    private final RecourseMapper recourseMapper;
    private final BusinessMapper businessMapper;
    private final RecourseLiabilityMapService recourseLiabilityMapService;

    /**
     * 构造 {@code RecourseAdminController} 并保存运行期协作者（含追索权连带责任地图聚合服务）。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param recourseMapper 追索持久化接口，用于读取追索主档、责任链和清偿记录。
     * @param businessMapper 业务持久化接口，用于读取同包票据明细。
     * @param recourseLiabilityMapService 追索权连带责任地图只读聚合服务。
     */
    @Autowired
    public RecourseAdminController(
        RecourseMapper recourseMapper,
        BusinessMapper businessMapper,
        RecourseLiabilityMapService recourseLiabilityMapService
    ) {
        this.recourseMapper = recourseMapper;
        this.businessMapper = businessMapper;
        this.recourseLiabilityMapService = recourseLiabilityMapService;
    }

    /**
     * 兼容仅查询追索台账的 2 参数构造器。
     *
     * <p>实现要点：委托 3 参数构造器并将连带责任地图服务置空，避免影响历史调用方。
     *
     * @param recourseMapper 追索持久化接口，用于读取追索主档、责任链和清偿记录。
     * @param businessMapper 业务持久化接口，用于读取同包票据明细。
     */
    public RecourseAdminController(
        RecourseMapper recourseMapper,
        BusinessMapper businessMapper
    ) {
        this(recourseMapper, businessMapper, null);
    }

    /**
     * 查询近期追索台账及其责任链、清偿记录与同包票据明细。
     *
     * <p>实现要点：将返回条数钳制在 1 至 200 之间，按每条追索记录汇总关联明细返回。
     *
     * @param limit 查询结果最大返回条数。
     * @return 包含 {@code recourses} 列表的响应体。
     */
    @GetMapping("/recourses")
    public Map<String, Object> ledger(
        @RequestParam(name = "limit", defaultValue = "50") int limit
    ) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (RecourseRecord recourse :
            recourseMapper.findRecentRecourses(safeLimit)) {
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("recourse", recourse);
            row.put(
                "responsibilities",
                recourseMapper.findResponsibilities(recourse.getId())
            );
            row.put(
                "settlements",
                recourseMapper.findSettlementsByRecourseId(recourse.getId())
            );
            row.put(
                "bills",
                businessMapper.findBillsByPackageNo(recourse.getPackageNo())
            );
            rows.add(row);
        }
        Map<String, Object> response = new LinkedHashMap<String, Object>();
        response.put("recourses", rows);
        return response;
    }

    /**
     * 按票据主键查询追索权连带责任地图（支持实战追索模式与拒付预演模式）。
     *
     * <p>实现要点：委托 {@link RecourseLiabilityMapService#buildForBill(Long)} 聚合双模式盾牌图谱，
     * 票据不存在时返回 HTTP 404。
     *
     * @param billId 目标票据主档主键。
     * @return 包含责任地图完整结构的响应实体；票据不存在时返回 404。
     */
    @GetMapping("/bills/{billId}/recourse-map")
    public ResponseEntity<Map<String, Object>> recourseMap(@PathVariable("billId") Long billId) {
        if (recourseLiabilityMapService == null) {
            return ResponseEntity.notFound().build();
        }
        Map<String, Object> map = recourseLiabilityMapService.buildForBill(billId);
        return map == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(map);
    }
}
