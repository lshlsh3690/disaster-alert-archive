package com.disaster.alert.alertapi.global.exception;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@DisplayName("GlobalExceptionHandler 응답 상태와 로그 레벨")
class GlobalExceptionHandlerWebTest {

    @RestController
    static class ThrowingController {
        @GetMapping("/missing")
        void missing() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "api/v1/alerts");
        }

        @PostMapping("/post-only")
        void postOnly() {
        }

        @GetMapping("/broken-pipe")
        void brokenPipe() throws IOException {
            throw new AsyncRequestNotUsableException("ServletOutputStream failed to flush",
                    new IOException("Broken pipe"));
        }

        @GetMapping("/server-error")
        void serverError() {
            throw new CustomException(ErrorCode.RANDOM_CODE_GENERATION_FAILED);
        }

        @GetMapping("/boom")
        void boom() {
            throw new IllegalStateException("boom");
        }
    }

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();
    private final Logger logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void startLogCapture() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void stopLogCapture() {
        logger.detachAppender(logs);
    }

    private MockHttpServletResponse call(String path) throws Exception {
        return mockMvc.perform(get(path)).andReturn().getResponse();
    }

    private long errorCount() {
        return logs.list.stream().filter(event -> event.getLevel() == Level.ERROR).count();
    }

    @Test
    void 없는_주소는_404이고_error를_남기지_않는다() throws Exception {
        MockHttpServletResponse response = call("/missing");

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(errorCount()).isZero();
    }

    @Test
    void 지원하지_않는_메서드는_405이고_Allow를_알려주며_error를_남기지_않는다() throws Exception {
        MockHttpServletResponse response = call("/post-only");

        assertThat(response.getStatus()).isEqualTo(405);
        assertThat(response.getHeader("Allow")).isEqualTo("POST");
        assertThat(errorCount()).isZero();
    }

    @Test
    void 상대가_연결을_끊으면_warn만_남기고_본문을_쓰지_않는다() throws Exception {
        MockHttpServletResponse response = call("/broken-pipe");

        assertThat(response.getContentAsString()).isEmpty();
        assertThat(errorCount()).isZero();
        assertThat(logs.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN);
        // 스택트레이스를 남기면 예외 클래스 이름이 든 줄이 생겨 점검 도구가 다시 에러로 센다
        assertThat(logs.list.get(0).getThrowableProxy()).isNull();
    }

    @Test
    void 코드가_5xx인_CustomException도_error를_남긴다() throws Exception {
        MockHttpServletResponse response = call("/server-error");

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(errorCount()).isEqualTo(1);
    }

    @Test
    void 진짜_서버_오류는_500이고_error를_남긴다() throws Exception {
        MockHttpServletResponse response = call("/boom");

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(errorCount()).isEqualTo(1);
    }
}
