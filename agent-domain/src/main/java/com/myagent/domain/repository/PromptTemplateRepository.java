package com.myagent.domain.repository;

import com.myagent.domain.model.PromptTemplate;

import java.util.Optional;

/**
 * 提示词模板仓储。只读取启用状态下的最高版本。
 */
public interface PromptTemplateRepository {

    Optional<PromptTemplate> findLatestEnabled(String code);
}
