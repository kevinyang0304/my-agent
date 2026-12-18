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

    public UsageController(UsageUseCase usageUseCase) {
        this.usageUseCase = usageUseCase;
    }

    @GetMapping("/summary")
    public ApiResponse<UsageSummary> summary(
            @RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(usageUseCase.summary(userId, from, to));
    }
}
