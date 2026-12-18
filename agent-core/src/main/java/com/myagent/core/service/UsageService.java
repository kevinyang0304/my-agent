package com.myagent.core.service;

import com.myagent.common.BizException;
import com.myagent.core.port.in.UsageSummary;
import com.myagent.core.port.in.UsageUseCase;
import com.myagent.domain.model.UsageDaily;
import com.myagent.domain.repository.UsageRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * 用量查询实现。默认统计最近 7 天，避免无参数时全表扫描。
 */
@Service
public class UsageService implements UsageUseCase {

    private static final int DEFAULT_DAYS = 7;

    private final UsageRepository usageRepository;
    private final Clock clock;

    public UsageService(UsageRepository usageRepository, Clock clock) {
        this.usageRepository = usageRepository;
        this.clock = clock;
    }

    @Override
    public UsageSummary summary(String userId, LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now(clock);
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_DAYS - 1L);
        if (start.isAfter(end)) {
            throw BizException.invalidParam("开始日期不能晚于结束日期");
        }
        List<UsageDaily> daily = usageRepository.range(userId, start, end);
        int callCount = daily.stream().mapToInt(UsageDaily::callCount).sum();
        long promptTokens = daily.stream().mapToLong(UsageDaily::promptTokens).sum();
        long completionTokens = daily.stream().mapToLong(UsageDaily::completionTokens).sum();
        return new UsageSummary(callCount, promptTokens, completionTokens, daily);
    }
}
