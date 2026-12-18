package com.myagent.core.port.in;

import java.time.LocalDate;

/**
 * 用量查询用例。
 */
public interface UsageUseCase {

    UsageSummary summary(String userId, LocalDate from, LocalDate to);
}
