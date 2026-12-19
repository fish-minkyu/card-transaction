package com.example.transaction.audit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD) // 메서드에만 붙일 수 있다.
@Retention(RetentionPolicy.RUNTIME) // 실행 중에도 이 표시가 남아 있어야 한다.
public @interface Audited {
}
