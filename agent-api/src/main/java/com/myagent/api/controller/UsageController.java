package com.myagent.api.controller;

import com.myagent.api.filter.AuthFilter;
import com.myagent.common.ApiResponse;
import com.myagent.core.port.in.UsageSummary;
import com.myagent.core.port.in.UsageUseCase;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 用量接口。日期缺省时由服务层补默认区间。
 */
@RestController
@RequestMapping("/api/usage")
public class UsageController {

    private final UsageUseCase usageUseCase;

    /**
     * 注入用量查询用例。
     * <p><b>注意：</b>统计口径、默认区间与用户隔离都在 core 层，接口层只做参数绑定，不要在这里加缓存或聚合逻辑。
     *
     * @param usageUseCase 用量查询用例
     */
    public UsageController(UsageUseCase usageUseCase) {
        this.usageUseCase = usageUseCase;
    }

    /**
     * 查询当前用户在指定日期区间的用量汇总。
     * <p><b>注意：</b>from/to 故意不给 defaultValue，缺省区间由服务层补齐，在此填默认值会覆盖服务层策略；
     * 日期只接受 ISO 格式（yyyy-MM-dd），格式不符会走类型转换异常统一返回 400；
     * 两个参数都可为 null，实现侧必须能处理"只传一端"的情况，不要在这里做非空假设。
     *
     * @param userId 当前登录用户 ID
     * @param from   统计起始日期（含），可为 null 表示交由服务层补默认值
     * @param to     统计结束日期（含），可为 null 表示交由服务层补默认值
     * @return 用量汇总结果
     */
    @GetMapping("/summary")
    public ApiResponse<UsageSummary> summary(
            @RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(usageUseCase.summary(userId, from, to));
    }
}
