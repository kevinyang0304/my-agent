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

    /**
     * 注入用量仓储与时钟，保证"今天"的判定与写入侧一致。
     * <p><b>注意：</b>Clock 必须与 ChatApplicationService 结算时使用同一个 Bean，否则读写两侧的统计日会错开，
     * 出现"刚用完却查不到"的诡异现象；本类不加事务注解，纯读场景无需事务。
     *
     * @param usageRepository 用量仓储，按日聚合记录
     * @param clock           统一时钟，用于推导默认查询区间
     */
    public UsageService(UsageRepository usageRepository, Clock clock) {
        this.usageRepository = usageRepository;
        this.clock = clock;
    }

    /**
     * 汇总指定区间内的调用次数与 token 消耗，缺省统计最近 7 天。
     * <p><b>注意：</b>from 与 to 为 null 时分别回退到"今天往前 7 天"和"今天"，区间为闭区间且包含两端；
     * 单次查询不设上限，调用方传入超长区间会拖慢数据库，超大跨度应由上层限流或限制为月末。
     *
     * @param userId 用量归属用户 ID
     * @param from   起始日期（含），为 null 时取结束日期往前 7 天
     * @param to     结束日期（含），为 null 时取今天
     * @return 区间内的调用次数、输入/输出 token 合计与逐日明细
     * @throws BizException 起始日期晚于结束日期时抛出参数非法
     */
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
