package com.researchos.common.aspect;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记需要记录请求日志的方法：URL、方法、IP、耗时、入参长度、响应码。
 * 入参只记录长度与摘要，不落全文，避免敏感信息与超长日志。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface WebLog {

    String value() default "";
}
