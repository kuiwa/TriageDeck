package com.triagedeck.learn.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.triagedeck.platform.trace.TraceIds;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** ResponseStatusException 的 reason 必须透传给前端（ADR-0122），否则界面只显示 VALIDATION_FAILED。 */
class LearnExceptionHandlerTest {

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new FailingController())
            .setControllerAdvice(new LearnExceptionHandler(new TraceIds()))
            .build();

    @Test
    void should_preserve_reason_as_message() throws Exception {
        mvc.perform(post("/api/learn/test/recognize"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("未能识别该框文字，请手动修改题目"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @RestController
    static class FailingController {

        @PostMapping("/api/learn/test/recognize")
        void recognize() {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "未能识别该框文字，请手动修改题目");
        }
    }
}
