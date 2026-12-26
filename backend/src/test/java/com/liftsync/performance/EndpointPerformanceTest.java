package com.liftsync.performance;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import com.google.firebase.messaging.FirebaseMessaging;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.liftsync.messaging.email.EmailPublisher;
import com.liftsync.messaging.notification.MobileNotificationPublisher;
import com.liftsync.messaging.video.VideoUploadPublisher;
import com.liftsync.performance.PerformanceReport.Row;
import com.liftsync.performance.PerformanceReport.Verdict;
import com.liftsync.repository.user.UserRepository;
import com.liftsync.scheduling.AccountDeletion;
import com.liftsync.scheduling.BlockAutomation;
import com.liftsync.scheduling.QuestionnaireAutomation;
import com.liftsync.scheduling.TokenCleanup;
import com.liftsync.service.storage.S3ObjectMetadata;
import com.liftsync.service.storage.S3Service;
import com.liftsync.util.query.QueryTrace;
import com.liftsync.util.query.QueryUtil;

import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;

/**
 * Times every endpoint through the full context against MySQL. GOOD at or under the category
 * objective, REGULAR up to the ceiling, FAIL above it; see {@link PerformanceWorld} for the data.
 */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, properties = {
        // Printing every statement to stdout would land inside the timed window.
        "spring.jpa.show-sql=false",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        // Signed URLs are cached in Redis when one is reachable: on a dev machine but not in CI.
        // Without it both environments presign every URL and time the same work.
        "spring.autoconfigure.exclude="
                + "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration,"
                + "org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration,"
                + "org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration,"
                + "org.springframework.boot.data.redis.autoconfigure.health.DataRedisHealthContributorAutoConfiguration,"
                + "org.springframework.boot.data.redis.autoconfigure.health.DataRedisReactiveHealthContributorAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(PerformanceWorld.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EndpointPerformanceTest {

    private static final int TIMED_RUNS = 5;
    private static final Path REPORT_FILE = Path.of("target", "performance-report.md");

    @MockitoBean
    private FirebaseMessaging firebaseMessaging;

    @MockitoBean
    private EmailPublisher emailPublisher;

    @MockitoBean
    private MobileNotificationPublisher mobileNotificationPublisher;

    @MockitoBean
    private VideoUploadPublisher videoUploadPublisher;

    // The every-minute block job would run mid-suite and turn scheduled fixtures into blocks.
    @MockitoBean
    private BlockAutomation blockAutomation;

    @MockitoBean
    private QuestionnaireAutomation questionnaireAutomation;

    @MockitoBean
    private TokenCleanup tokenCleanup;

    @MockitoBean
    private AccountDeletion accountDeletion;

    @MockitoSpyBean
    private S3Service s3Service;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PerformanceWorld world;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    private PerformanceReport report;

    @BeforeAll
    void prepare() {
        stubS3NetworkCalls();

        PerformanceCleanup cleanup = new PerformanceCleanup(jdbc);
        cleanup.wipe();
        cleanup.verifySeededRows();
        verifyTracing();

        long started = System.nanoTime();
        world.seed();
        report = new PerformanceReport(multiplier(), TIMED_RUNS, (System.nanoTime() - started) / 1e9);
    }

    @TestFactory
    Stream<DynamicTest> endpoints() {
        List<PerformanceCase> cases = allCases();
        Set<String> registered = EndpointCoverage.registered(handlerMapping);
        report.coverage(EndpointCoverage.uncovered(registered, cases), EndpointCoverage.stale(registered, cases));

        // Every endpoint is warmed before any is timed, so the first cases don't pay for a cold JVM.
        Map<String, WarmUp> warmUps = new LinkedHashMap<>();
        for (PerformanceCase performanceCase : cases) {
            warmUps.put(performanceCase.key(), warmUp(performanceCase));
        }

        return cases.stream().map(performanceCase -> DynamicTest.dynamicTest(performanceCase.key(),
                () -> measure(performanceCase, warmUps.get(performanceCase.key()))));
    }

    @AfterAll
    void publish() throws Exception {
        if (report != null) {
            report.print(REPORT_FILE);
            report.write(REPORT_FILE);
        }
    }

    private List<PerformanceCase> allCases() {
        List<PerformanceCase> cases = new ArrayList<>();
        cases.addAll(AuthPerformanceCases.cases(world));
        cases.addAll(UserPerformanceCases.cases(world));
        cases.addAll(AdminPerformanceCases.cases(world));
        cases.addAll(AthletePerformanceCases.cases(world));
        cases.addAll(CoachPerformanceCases.cases(world));
        cases.addAll(MetricsPerformanceCases.cases(world));
        cases.addAll(BlockPerformanceCases.cases(world));
        cases.addAll(ChatPerformanceCases.cases(world));
        cases.addAll(NutritionPerformanceCases.cases(world));
        cases.addAll(QuestionnairePerformanceCases.cases(world));

        Set<String> keys = new HashSet<>();
        for (PerformanceCase performanceCase : cases) {
            if (!keys.add(performanceCase.key())) {
                throw new IllegalStateException("Two cases for " + performanceCase.key());
            }
        }
        // Reads are timed first, before any timed write has added rows.
        cases.sort(Comparator.comparing(PerformanceCase::writes));
        return cases;
    }

    private record WarmUp(QueryTrace trace, String failure) {
    }

    private WarmUp warmUp(PerformanceCase performanceCase) {
        QueryTrace trace = null;
        try {
            RequestBuilder request = performanceCase.factory().build(new CaseRun(performanceCase, world, 0));
            QueryUtil.start(performanceCase.key());
            MvcResult result;
            try {
                result = mockMvc.perform(request).andReturn();
            } finally {
                trace = QueryUtil.stopTrace();
            }
            return new WarmUp(trace, statusFailure(performanceCase, result));
        } catch (Throwable e) {
            QueryUtil.stopTrace();
            return new WarmUp(trace, "warm-up threw " + e);
        }
    }

    private void measure(PerformanceCase performanceCase, WarmUp warmUp) throws Exception {
        if (warmUp.failure() != null) {
            failed(performanceCase, warmUp.trace(), warmUp.failure());
            return;
        }

        double[] millis = new double[TIMED_RUNS];
        for (int run = 1; run <= TIMED_RUNS; run++) {
            RequestBuilder request = performanceCase.factory().build(new CaseRun(performanceCase, world, run));
            long started = System.nanoTime();
            MvcResult result = mockMvc.perform(request).andReturn();
            millis[run - 1] = (System.nanoTime() - started) / 1e6;

            String failure = statusFailure(performanceCase, result);
            if (failure != null) {
                failed(performanceCase, warmUp.trace(), "run " + run + ": " + failure);
                return;
            }
        }

        Arrays.sort(millis);
        double median = millis[TIMED_RUNS / 2];
        long objective = scaled(performanceCase.category().objectiveMs);
        long ceiling = scaled(Optional.ofNullable(performanceCase.ceilingOverrideMs())
                .orElse(performanceCase.category().ceilingMs));
        Verdict verdict = median <= objective ? Verdict.GOOD : median <= ceiling ? Verdict.REGULAR : Verdict.FAIL;
        String note = performanceCase.overrideReason() == null ? null : "ceiling override: " + performanceCase.overrideReason();
        if (performanceCase.knownBroken() != null) {
            note = "marked broken but answered - remove .broken(...) from the case";
        }

        report.add(new Row(performanceCase, verdict, median, millis[0], millis[TIMED_RUNS - 1],
                objective, ceiling, warmUp.trace(), note));

        if (verdict == Verdict.FAIL) {
            fail(String.format(Locale.ROOT, "%s: median %.1f ms is above the %d ms ceiling",
                    performanceCase.key(), median, ceiling));
        }
    }

    private void failed(PerformanceCase performanceCase, QueryTrace trace, String failure) {
        boolean knownBroken = performanceCase.knownBroken() != null;
        long ceiling = scaled(Optional.ofNullable(performanceCase.ceilingOverrideMs())
                .orElse(performanceCase.category().ceilingMs));
        report.add(new Row(performanceCase, knownBroken ? Verdict.BROKEN : Verdict.FAIL, Double.NaN, Double.NaN, Double.NaN,
                scaled(performanceCase.category().objectiveMs), ceiling, trace,
                knownBroken ? "known bug: " + performanceCase.knownBroken() : failure));
        if (!knownBroken) {
            fail(performanceCase.key() + ": " + failure);
        }
    }

    private static String statusFailure(PerformanceCase performanceCase, MvcResult result) {
        int status = result.getResponse().getStatus();
        if (status == performanceCase.expectedStatus()) {
            return null;
        }
        String body = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        if (body.length() > 300) {
            body = body.substring(0, 300) + "...";
        }
        Exception resolved = result.getResolvedException();
        return "expected status " + performanceCase.expectedStatus() + " but was " + status
                + (body.isBlank() ? "" : ", body " + body)
                + (resolved == null ? "" : ", " + resolved.getClass().getSimpleName() + ": " + resolved.getMessage());
    }

    private void verifyTracing() {
        QueryUtil.start("tracing probe");
        userRepository.count();
        QueryTrace probe = QueryUtil.stopTrace();
        if (probe == null || probe.getTotal() == 0) {
            throw new IllegalStateException("QueryUtil recorded no statements. DebugConfigurer only enables it when"
                    + " EnvironmentUtil.isDevelopment(), i.e. app.domain is a localhost address in application-test.yml.");
        }
    }

    private void stubS3NetworkCalls() {
        doNothing().when(s3Service).delete(any());
        doReturn(List.of()).when(s3Service).deleteAll(any());
        doReturn(new S3ObjectMetadata(12_000_000L, "video/mp4")).when(s3Service).getS3Object(anyString());
        doReturn(Optional.of(new S3ObjectMetadata(12_000_000L, "video/mp4"))).when(s3Service).findObjectMetadata(anyString());
        doAnswer(invocation -> invocation.getArgument(1)).when(s3Service).uploadCoachTitle(any(), anyString());
        doAnswer(invocation -> invocation.getArgument(1)).when(s3Service).uploadAvatar(any(), anyString());
        doAnswer(invocation -> invocation.getArgument(1)).when(s3Service).uploadCoachingLogo(any(), anyString());
        doAnswer(invocation -> invocation.getArgument(1)).when(s3Service).uploadQuestionnaireRespPhoto(any(), anyString());
        doNothing().when(s3Service).uploadFile(anyString(), anyString(), any());
    }

    private long scaled(long millis) {
        return Math.round(millis * multiplier());
    }

    private static double multiplier() {
        String value = System.getProperty("perf.threshold-multiplier", System.getenv("PERF_THRESHOLD_MULTIPLIER"));
        return value == null || value.isBlank() ? 1.0 : Double.parseDouble(value);
    }
}
