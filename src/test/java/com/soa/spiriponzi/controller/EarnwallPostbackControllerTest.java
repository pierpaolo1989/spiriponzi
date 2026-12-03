package com.soa.spiriponzi.controller;

import com.soa.spiriponzi.service.OfferwallService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EarnwallPostbackControllerTest {

    @Test
    void acceptsEarnwallFormPostAndReturnsProviderAcknowledgement() throws Exception {
        OfferwallService service = mock(OfferwallService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new EarnwallPostbackController(service)).build();

        mvc.perform(post("/earnwall/postback")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("subId", "10")
                        .param("transId", "tx-1")
                        .param("reward", "15.9")
                        .param("status", "1")
                        .param("debug", "0")
                        .param("signature", "signed-value"))
                .andExpect(status().isOk())
                .andExpect(content().string("ok"));

        verify(service).processEarnwallCallback("10", "tx-1", "15.9", "1", "0", "signed-value");
    }

    @Test
    void acceptsEarnwallMultipartPostAndReturnsProviderAcknowledgement() throws Exception {
        OfferwallService service = mock(OfferwallService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new EarnwallPostbackController(service)).build();

        mvc.perform(multipart("/earnwall/postback")
                        .param("subId", "10")
                        .param("transId", "tx-1")
                        .param("reward", "15.9")
                        .param("status", "1")
                        .param("debug", "0")
                        .param("signature", "signed-value"))
                .andExpect(status().isOk())
                .andExpect(content().string("ok"));

        verify(service).processEarnwallCallback("10", "tx-1", "15.9", "1", "0", "signed-value");
    }

    @Test
    void acceptsEarnwallQueryGetAndReturnsProviderAcknowledgement() throws Exception {
        OfferwallService service = mock(OfferwallService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new EarnwallPostbackController(service)).build();

        mvc.perform(get("/earnwall/postback")
                        .param("subId", "10")
                        .param("transId", "tx-1")
                        .param("reward", "15.9")
                        .param("status", "1")
                        .param("debug", "0")
                        .param("signature", "signed-value"))
                .andExpect(status().isOk())
                .andExpect(content().string("ok"));

        verify(service).processEarnwallCallback("10", "tx-1", "15.9", "1", "0", "signed-value");
    }
}
