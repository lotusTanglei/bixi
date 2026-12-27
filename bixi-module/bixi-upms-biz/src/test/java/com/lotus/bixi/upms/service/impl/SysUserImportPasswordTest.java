package com.lotus.bixi.upms.service.impl;

import com.lotus.bixi.common.security.util.PasswordPolicyValidator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Imported users get a phone-derived initial credential that passes the login policy. */
class SysUserImportPasswordTest {

    @Test
    void importedUserInitialPasswordSatisfiesPasswordPolicy() {
        assertThat(PasswordPolicyValidator.isStrong(SysUserServiceImpl.initialImportPassword("13800000000"))).isTrue();
        assertThat(PasswordPolicyValidator.isStrong(SysUserServiceImpl.initialImportPassword("+86 13800000000"))).isTrue();
    }
}
