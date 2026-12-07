package com.researchos.common.i18n;

import com.researchos.common.result.ResultCode;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

/**
 * 错误码文案解析：按当前请求语言取 i18n 文案，缺失时回退 ResultCode 默认中文。
 */
@Component
public class MessageResolver {

    private final MessageSource messageSource;

    public MessageResolver(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    public String resolve(ResultCode code) {
        String key = "result." + code.getCode();
        return messageSource.getMessage(key, null, code.getMessage(), LocaleContextHolder.getLocale());
    }
}
