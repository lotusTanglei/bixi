package com.lotus.bixi.upms.service.impl;

import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.upms.api.entity.SysPost;
import com.lotus.bixi.upms.api.vo.PostExcelVO;
import com.lotus.bixi.upms.mapper.SysPostMapper;
import com.pig4cloud.plugin.excel.vo.ErrorMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** UPMS-DATA-05: post import validates every row before it writes and maps the Excel columns onto the entity. */
class SysPostImportValidationTest {

    private SysPostMapper baseMapper;
    private SysPostServiceImpl service;

    @BeforeEach
    void setUp() {
        baseMapper = mock(SysPostMapper.class);
        service = new SysPostServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", baseMapper);
        when(baseMapper.selectList(any())).thenReturn(new ArrayList<SysPost>());
        when(baseMapper.insert(any(SysPost.class))).thenReturn(1);
    }

    @Test
    void inFileDuplicateCodesAreRejectedBeforeAnyWrite() {
        BindingResult bindingResult = bindingResult(new ArrayList<ErrorMessage>());

        R result = service.importPost(List.of(row("岗位A", "post_a", 1), row("岗位B", "post_a", 2)), bindingResult);

        assertThat(result.getCode()).isNotZero();
        assertThat(errorTexts(bindingResult)).anyMatch(text -> text.contains("导入文件中重复"));
        verify(baseMapper, never()).insert(any(SysPost.class));
    }

    @Test
    void missingSortIsReportedBeforeAnyWrite() {
        BindingResult bindingResult = bindingResult(new ArrayList<ErrorMessage>());
        PostExcelVO row = row("岗位A", "post_a", null);

        R result = service.importPost(List.of(row), bindingResult);

        assertThat(result.getCode()).isNotZero();
        assertThat(errorTexts(bindingResult)).anyMatch(text -> text.contains("岗位排序不能为空"));
        verify(baseMapper, never()).insert(any(SysPost.class));
    }

    @Test
    void preExistingBindingErrorsBlockEveryWrite() {
        List<ErrorMessage> errors = new ArrayList<>();
        errors.add(new ErrorMessage(1L, Set.of("岗位标识格式不正确")));
        BindingResult bindingResult = bindingResult(errors);

        R result = service.importPost(List.of(row("岗位A", "post_a", 1)), bindingResult);

        assertThat(result.getCode()).isNotZero();
        verify(baseMapper, never()).insert(any(SysPost.class));
    }

    @Test
    void validRowsAreWrittenWithExplicitColumnMapping() {
        BindingResult bindingResult = bindingResult(new ArrayList<ErrorMessage>());

        R result = service.importPost(List.of(row("岗位A", "post_a", 1), row("岗位B", "post_b", 2)), bindingResult);

        assertThat(result.getCode()).isZero();
        ArgumentCaptor<SysPost> captor = ArgumentCaptor.forClass(SysPost.class);
        verify(baseMapper, times(2)).insert(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(SysPost::getName, SysPost::getCode, SysPost::getSn, SysPost::getRemark)
                .containsExactly(tuple("岗位A", "post_a", 1, "描述"), tuple("岗位B", "post_b", 2, "描述"));
    }

    @Test
    void importIsTransactionalForEveryException() throws Exception {
        var annotation = SysPostServiceImpl.class.getMethod("importPost", List.class, BindingResult.class)
                .getAnnotation(org.springframework.transaction.annotation.Transactional.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.rollbackFor()).contains(Exception.class);
    }

    private static BindingResult bindingResult(List<ErrorMessage> errors) {
        return new WebDataBinder(errors, "excel").getBindingResult();
    }

    @SuppressWarnings("unchecked")
    private static List<String> errorTexts(BindingResult bindingResult) {
        List<ErrorMessage> errors = (List<ErrorMessage>) bindingResult.getTarget();
        return errors.stream().flatMap(error -> error.getErrors().stream()).toList();
    }

    private static PostExcelVO row(String name, String code, Integer sort) {
        PostExcelVO row = new PostExcelVO();
        row.setLineNum(1L);
        row.setPostName(name);
        row.setPostCode(code);
        row.setPostSort(sort);
        row.setRemark("描述");
        return row;
    }
}
