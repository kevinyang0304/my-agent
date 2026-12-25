package com.myagent.api.advice;

import com.myagent.common.ApiResponse;
import com.myagent.common.BizException;
import com.myagent.common.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.stream.Collectors;

/**
 * 全局异常转换。所有异常都转换为标准响应体，绝不把堆栈返回给调用方。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 把业务异常翻译成与 errorCode 一致的 HTTP 响应。
     * <p><b>注意：</b>状态码必须取自异常自带的 errorCode，不能在这一层统一改成 500，
     * 否则限流 429、未授权 401 等语义会被抹平成服务器错误；响应里只透出 BizException 的 message，
     * 不要附加异常类型或堆栈，否则会把内部实现细节暴露给调用方。
     *
     * @param e 业务层主动抛出的异常，errorCode 非 null
     * @return 状态码与 errorCode 映射一致的统一响应体，data 为空
     */
    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>> handleBiz(BizException e) {
        return ResponseEntity.status(e.errorCode().httpStatus())
                .body(ApiResponse.error(e.errorCode(), e.getMessage()));
    }

    /**
     * 汇总 @Valid 校验失败信息，拼成 "字段: 提示" 形式的一条可读文案。
     * <p><b>注意：</b>这里只取 fieldErrors，类级别或跨字段校验产生的 globalErrors 不会出现在响应里；
     * 多条错误按 BindingResult 的遍历顺序用 "; " 拼接，前端不要按位置解析这条文案，
     * 字段名直接来自 Java 属性名而非 JSON 字段名，字段重命名会让提示对不上前端。
     *
     * @param e Spring 在 @Valid 校验失败后抛出的绑定异常，绑定结果非 null
     * @return 400 响应，错误码固定为 INVALID_PARAM
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return ResponseEntity.badRequest().body(ApiResponse.error(ErrorCode.INVALID_PARAM, message));
    }

    /**
     * 处理请求参数类型转换失败，例如把非数字传给 int 参数、日期不符合 ISO 格式。
     * <p><b>注意：</b>只回显参数名 getName()，不回显用户传入的原始值，避免把外部输入原样反射进响应；
     * 该异常不会进入 handleOther，因此没有日志落盘，排查参数问题时只能依赖 TraceIdFilter 的访问日志。
     *
     * @param e Spring 类型转换失败异常，参数名可能为 null（如构造函数绑定场景）
     * @return 400 响应，错误码固定为 INVALID_PARAM
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest()
                .body(ApiResponse.error(ErrorCode.INVALID_PARAM, "参数格式不正确: " + e.getName()));
    }

    /**
     * 兜底处理所有未被前面处理器匹配的异常，保证接口始终返回标准 JSON 而不是容器默认错误页。
     * <p><b>注意：</b>堆栈只写服务端日志（log.error 带 Throwable），响应体固定为通用提示，
     * 绝不能把 e.getMessage() 拼进去，否则 SQL 片段、内网地址、依赖库版本都会顺着 500 泄露出去；
     * 这里必须捕获 Exception 而不是更窄的类型，否则漏网的运行时异常会由容器接管并破坏响应结构。
     *
     * @param e 未被其它处理器匹配的异常，可能为任意运行时或受检异常
     * @return 500 响应，错误码固定为 INTERNAL_ERROR
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleOther(Exception e) {
        log.error("未处理异常", e);
        return ResponseEntity.status(ErrorCode.INTERNAL_ERROR.httpStatus())
                .body(ApiResponse.error(ErrorCode.INTERNAL_ERROR, "服务异常，请稍后重试"));
    }
}
