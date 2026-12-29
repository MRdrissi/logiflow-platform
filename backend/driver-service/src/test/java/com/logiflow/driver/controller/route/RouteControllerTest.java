package com.logiflow.driver.controller.route;

import com.logiflow.driver.application.query.RouteQueries;
import com.logiflow.driver.controller.error.ApiExceptionHandler;
import com.logiflow.driver.domain.exception.route.RouteNotFoundException;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RouteControllerTest {

    private final RouteQueries routes = mock(RouteQueries.class);

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new RouteController(routes), new RouteSupervisionController(routes))
            .setControllerAdvice(new ApiExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC)))
            .build();

    private ResultActions call(String path) throws Exception {

        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "none").subject("account-1").build();

        return mvc.perform(get("/api/drivers/me" + path)
                .principal(new JwtAuthenticationToken(token)));
    }

    @Test
    void returnsTheContractBody() throws Exception {
        when(routes.current("account-1")).thenReturn(ROUTE);

        call("/route").andExpect(status().isOk())
                .andExpect(content().json(ROUTE_BODY, JsonCompareMode.STRICT));
    }

    @Test
    void returnsOneRoute() throws Exception {
        when(routes.detail("account-1", "RT-038")).thenReturn(ROUTE);

        call("/routes/RT-038").andExpect(status().isOk())
                .andExpect(jsonPath("$.reference").value("RT-038"));
    }

    @Test
    void returnsTheRouteOfAnyDriverToAnAdministrator() throws Exception {
        UUID known = UUID.randomUUID();
        UUID unknown = UUID.randomUUID();
        when(routes.detail(known)).thenReturn(ROUTE);
        when(routes.detail(unknown)).thenThrow(new RouteNotFoundException());

        mvc.perform(get("/api/drivers/routes/" + known)).andExpect(status().isOk())
                .andExpect(content().json(ROUTE_BODY, JsonCompareMode.STRICT));
        mvc.perform(get("/api/drivers/routes/" + unknown)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"));
        mvc.perform(get("/api/drivers/routes/RT-038")).andExpect(status().isBadRequest());
    }

    @Test
    void explainsAMissingRoute() throws Exception {
        when(routes.current("account-1")).thenThrow(new RouteNotFoundException());

        call("/route").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"));
    }
}
