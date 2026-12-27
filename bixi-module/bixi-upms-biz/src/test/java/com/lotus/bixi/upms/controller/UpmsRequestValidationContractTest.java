package com.lotus.bixi.upms.controller;

import com.lotus.bixi.upms.api.entity.SysDict;
import com.lotus.bixi.upms.api.entity.SysPost;
import com.lotus.bixi.upms.api.entity.SysSensitiveWord;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Guards request-body validation wiring that the management permission tests do not exercise. */
class UpmsRequestValidationContractTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void sysDictRequiresTypeAndName() {
        SysDict dict = new SysDict();
        dict.setSn(0);
        Set<String> messages = VALIDATOR.validate(dict).stream()
                .map(ConstraintViolation::getMessage).collect(Collectors.toSet());
        assertThat(messages).contains("字典类型不能为空", "字典名称不能为空");

        dict.setType("demo_type");
        dict.setName("示例字典");
        assertThat(VALIDATOR.validate(dict)).isEmpty();
    }

    @Test
    void mutableManagementEndpointsDeclareValidRequestBodies() throws NoSuchMethodException {
        assertValidParameter(SysPostController.class.getMethod("save", SysPost.class));
        assertValidParameter(SysPostController.class.getMethod("updateById", SysPost.class));
        assertValidParameter(SysSensitiveWordController.class.getMethod("save", SysSensitiveWord.class));
        assertValidParameter(SysSensitiveWordController.class.getMethod("update", SysSensitiveWord.class));
    }

    private static void assertValidParameter(Method method) {
        boolean hasValid = Arrays.stream(method.getParameterAnnotations())
                .flatMap(Arrays::stream)
                .anyMatch(annotation -> annotation instanceof Valid);
        assertThat(hasValid)
                .as("%s.%s must declare a @Valid request body", method.getDeclaringClass().getSimpleName(), method.getName())
                .isTrue();
    }
}
