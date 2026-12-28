package com.triagedeck.invest.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.triagedeck.invest.config.InvestProperties;

class NotificationCryptoTest {

    @Test
    void should_encrypt_decrypt_and_mask_endpoint() {
        InvestProperties properties = new InvestProperties();
        properties.setSecretKey("unit-test-secret");
        NotifyCrypto crypto = new NotifyCrypto(properties);
        String cipher = crypto.encrypt("https://oapi.dingtalk.com/robot/send?access_token=secret");
        assertThat(cipher).isNotEqualTo("https://oapi.dingtalk.com/robot/send?access_token=secret");
        assertThat(crypto.decrypt(cipher)).isEqualTo("https://oapi.dingtalk.com/robot/send?access_token=secret");
        assertThat(NotificationService.maskEndpoint("https://oapi.dingtalk.com/robot/send?access_token=secret"))
                .contains("oapi.dingtalk.com").doesNotContain("access_token=secret").contains("?***");
    }
}
