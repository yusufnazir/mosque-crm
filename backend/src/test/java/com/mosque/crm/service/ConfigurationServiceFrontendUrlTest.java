package com.mosque.crm.service;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.mosque.crm.entity.Configuration;
import com.mosque.crm.repository.ConfigurationRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Members receive these values inside links (set-password, invitation, member guide), so a wrong
 * fallback puts an unusable URL into an email or WhatsApp message.
 */
@ExtendWith(MockitoExtension.class)
class ConfigurationServiceFrontendUrlTest {

    @Mock private ConfigurationRepository configurationRepository;
    @InjectMocks private ConfigurationService service;

    private void stub(String name, String value) {
        Configuration configuration = new Configuration();
        configuration.setName(name);
        configuration.setValue(value);
        when(configurationRepository.findGlobalByName(name)).thenReturn(Optional.of(configuration));
    }

    @Test
    void anExplicitFrontendDomainWins() {
        stub("APP_FRONTEND_BASE_DOMAIN", "memflox.com");

        assertThat(service.getFrontendBaseDomain()).isEqualTo("memflox.com");
    }

    /** APP_BASE_DOMAIN is the tenant root the login page already uses, with a Settings field. */
    @Test
    void theTenantRootDomainIsUsedWhenNoFrontendDomainIsSet() {
        when(configurationRepository.findGlobalByName("APP_FRONTEND_BASE_DOMAIN")).thenReturn(Optional.empty());
        stub("APP_BASE_DOMAIN", "memflox.com");

        assertThat(service.getFrontendBaseDomain()).isEqualTo("memflox.com");
    }

    @Test
    void theProtocolFollowsTheConfiguredAppBaseUrl() {
        when(configurationRepository.findGlobalByName("APP_FRONTEND_PROTOCOL")).thenReturn(Optional.empty());
        stub("APP_BASE_URL", "https://auth.memflox.com");

        assertThat(service.getFrontendProtocol()).isEqualTo("https");
    }

    @Test
    void anExplicitProtocolWinsOverTheBaseUrl() {
        stub("APP_FRONTEND_PROTOCOL", "https");

        assertThat(service.getFrontendProtocol()).isEqualTo("https");
    }
}
