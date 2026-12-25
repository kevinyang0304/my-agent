package com.myagent.domain.repository;

import com.myagent.domain.model.PromptTemplate;

import java.util.Optional;

/**
 * 提示词模板仓储。只读取启用状态下的最高版本。
 */
public interface PromptTemplateRepository {

    /**
     * 取某个模板编码下已启用的最高版本，是运行时解析提示词的唯一入口。
     * <p><b>注意：</b>灰度与回滚都靠"启用某个版本"实现，因此同一 code 的启用态必须收敛到唯一版本；
     * 返回 empty 表示该编码不存在或全部被禁用，调用方要准备兜底提示词，不能直接解引用。
     *
     * @param code 模板编码，业务侧稳定的逻辑名而非主键
     * @return 已启用的最高版本模板；无可用版本时返回 Optional.empty()
     */
    Optional<PromptTemplate> findLatestEnabled(String code);
}
