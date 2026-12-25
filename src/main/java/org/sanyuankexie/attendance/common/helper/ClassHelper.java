package org.sanyuankexie.attendance.common.helper;

import java.lang.reflect.Field;

public class ClassHelper {
    public static Field getObjectField(Class<?> klass, String fieldName) throws NoSuchFieldException {
        Class<?> current = klass;
        while (current != null) {
            for (Field field : current.getDeclaredFields()) {
                if (field.getName().equals(fieldName)) {
                    return field;
                }
            }
            current = current.getSuperclass();
        }
        throw new NoSuchFieldException("No such field: " + fieldName);
    }

    public static Field getObjectField(Object any, String fieldName) throws NoSuchFieldException {
        return getObjectField(any.getClass(), fieldName);
    }

    public static Object getObjectFieldValue(Object any, String fieldName) throws IllegalAccessException, NoSuchFieldException {
        Field field = getObjectField(any.getClass(), fieldName);
        field.setAccessible(true);
        return field.get(any);
    }

    public static void setObjectFieldValue(Object any, String fieldName, Object value) throws IllegalAccessException, NoSuchFieldException {
        Field field = getObjectField(any.getClass(), fieldName);
        field.setAccessible(true);
        field.set(any, value);
    }
}
