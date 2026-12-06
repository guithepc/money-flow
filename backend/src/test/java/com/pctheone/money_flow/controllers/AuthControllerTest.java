package com.pctheone.money_flow.controllers;

import com.pctheone.money_flow.services.AuthService;
import com.pctheone.money_flow.services.OwnerService;
import com.pctheone.money_flow.services.RefreshTokenService;
import com.pctheone.money_flow.utils.LegalTerms;
import com.pctheone.money_flow.utils.PasswordPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class AuthControllerTest {

    private static final String REGISTER_URL = "/api/auth/register";

    AuthService authService;
    OwnerService ownerService;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        authService = Mockito.mock(AuthService.class);
        Mockito.when(authService.generateToken(ArgumentMatchers.any())).thenReturn("jwt");
        //---- Real rule check (OwnerServiceImpl applies PasswordPolicy), the rest of registration mocked.
        ownerService = Mockito.mock(OwnerService.class);
        Mockito.when(ownerService.registerOwner(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any())).thenAnswer(invocation -> {
            PasswordPolicy.check(invocation.getArgument(2));
            return Optional.of(9);
        });

        //---- Register also starts a session (#24): the refresh token itself is covered by AuthSessionControllerTest.
        RefreshTokenService refreshTokenService = Mockito.mock(RefreshTokenService.class);
        Mockito.when(refreshTokenService.issue(ArgumentMatchers.any(), ArgumentMatchers.any())).thenReturn("refresh");

        AuthController controller = new AuthController();
        controller.authService = authService;
        controller.ownerService = ownerService;
        controller.refreshTokenService = refreshTokenService;
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void registerRejectsWeakPassword() throws Exception {
        register("short").andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("WEAK_PASSWORD"));

        Mockito.verify(authService, Mockito.never()).generateToken(ArgumentMatchers.any());
    }

    @Test
    void registerAcceptsValidPassword() throws Exception {
        register("long-enough-1").andExpect(status().isOk()).andExpect(jsonPath("$.token").value("jwt"));
    }

    //---- The reset link was only ever delivered by the Telegram bot, which is gone: recovery goes through support.
    @Test
    void passwordResetEndpointsAreGone() throws Exception {
        mockMvc.perform(post("/api/auth/password-reset/request").contentType(MediaType.APPLICATION_JSON).content("{\"email\": \"a@b.c\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/auth/password-reset/confirm").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }

    private ResultActions register(String password) throws Exception {
        return mockMvc.perform(post(REGISTER_URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"G\", \"email\": \"new@example.com\", \"password\": \"" + password
                        + "\", \"acceptedTermsVersion\": \"" + LegalTerms.CURRENT_VERSION + "\"}"));
    }
}
