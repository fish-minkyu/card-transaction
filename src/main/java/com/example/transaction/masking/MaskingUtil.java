package com.example.transaction.masking;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.StringJoiner;

public class MaskingUtil {
    private static final String BACK_PACKAGE = "com.example.transaction";

    // new MaskingUtil() 막기
    private MaskingUtil() {}

    public static String toMaskedString(Object obj) {
        if (obj == null) {
            return "null";
        }

        // 1. 무슨 클래스인지 물어보기
        Class<?> clazz = obj.getClass();

        // 내가 만든 클래스가 아니라면(Long, String 등) 그대로 출력
        if (!clazz.getPackageName().startsWith(BACK_PACKAGE)) {
            return String.valueOf(obj);
        }

        StringJoiner joiner = new StringJoiner(", ", clazz.getSimpleName() + "{", "}");

        // 2. 필드 목록 가져오기
        for (Field field : clazz.getDeclaredFields()) {
            // static 필드는 객체 값이 아니니 건더 뜀
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }

            // 3. private이어도 읽을 수 있게 허락받기
            field.setAccessible(true);

            Object value;
            try {
                // 4. 이 객체에서 해당 필드 값 꺼내기
                value = field.get(obj);
            } catch (IllegalAccessException e) {
                value = "?";
            }

            // 5. @Masked가 붙어 있으면 가리기
            if (field.isAnnotationPresent(Masked.class) && value != null) {
                value = mask(value.toString());
            }

            joiner.add(field.getName() + "=" + value);
        }

        return joiner.toString();
    }

    // 앞 4자리, 뒤 4자리만 남기고 가운데 숫자를 *로
    static String mask(String raw) {
        StringBuffer sb = new StringBuffer(raw);
        for (int i = 4; i < raw.length() -4; i++) {
            if (Character.isDigit(sb.charAt(i))) {
                sb.setCharAt(i, '*');
            }
        }

        return sb.toString();
    }
}
