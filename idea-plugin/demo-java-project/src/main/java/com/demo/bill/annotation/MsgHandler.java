package com.demo.bill.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 模拟业务系统常用的自定义报文路由注解（用于验证 F-02 ⚡ 小闪电注解路由识别）。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface MsgHandler {
    String value();
}
