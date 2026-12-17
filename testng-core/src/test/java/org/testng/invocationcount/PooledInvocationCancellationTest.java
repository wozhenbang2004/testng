package org.testng.invocationcount;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.testng.ITestContext;
import org.testng.ITestResult;
import org.testng.Reporter;
import org.testng.TestListenerAdapter;
import org.testng.TestNG;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.testng.invocationcount.samples.issue3804.PooledInvocationSample;
import org.testng.xml.XmlClass;
import org.testng.xml.XmlInclude;
import org.testng.xml.XmlSuite;
import org.testng.xml.XmlTest;
import test.TestHelper;

/** What happens to pooled invocations that have not started when one fails. */
public class PooledInvocationCancellationTest {

  @DataProvider
  public Object[][] options() {
    return new Object[][] {
      {"annotated", false, 2, 1, 2}, {"pooled", true, 2, 1, 2}, {"pooled", false, 4, 3, 0}
    };
  }

  @Test(dataProvider = "options")
  public void onlyUnstartedInvocationsAreSkipped(
      String method, boolean global, int executed, int passed, int skipped) throws IOException {
    TestListenerAdapter listener = run(method, global);
    assertThat(listener.getFailedTests())
        .singleElement()
        .satisfies(
            result -> {
              assertThat(result.getThrowable())
                  .isInstanceOf(IllegalStateException.class)
                  .hasMessage("first invocation failed");
              PooledInvocationSample sample = (PooledInvocationSample) result.getInstance();
              assertThat(sample.starts.get()).isEqualTo(executed);
              assertThat(sample.setups.get()).isEqualTo(executed);
              assertThat(sample.teardowns.get()).isEqualTo(executed);
            });
    assertThat(listener.getPassedTests()).hasSize(passed);
    assertThat(listener.getSkippedTests())
        .hasSize(skipped)
        .allSatisfy(
            result -> {
              assertThat(result.wasRetried()).isFalse();
              assertThat(result.getParameters()).isEmpty();
            });
    assertThat(listener.getTestContexts().get(0).getAllTestMethods())
        .singleElement()
        .satisfies(invoked -> assertThat(invoked.getCurrentInvocationCount()).isEqualTo(4));
  }

  @DataProvider
  public Object[][] dataProviders() {
    return new Object[][] {{"pooledRows"}, {"pooledParallelRows"}};
  }

  @Test(dataProvider = "dataProviders")
  public void rowsOfAnInvocationThatHasStartedStillRun(String method) throws IOException {
    TestListenerAdapter listener = run(method, false);
    assertThat(listener.getFailedTests())
        .singleElement()
        .satisfies(
            result -> {
              assertThat(result.getThrowable())
                  .isInstanceOf(IllegalStateException.class)
                  .hasMessage("first invocation failed");
              assertThat(result.getParameters()).containsExactly("first");
              PooledInvocationSample sample = (PooledInvocationSample) result.getInstance();
              assertThat(sample.starts.get()).isEqualTo(2);
              assertThat(sample.laterRows.get()).isEqualTo(2);
            });
    assertThat(listener.getPassedTests())
        .extracting(result -> result.getParameters()[0])
        .containsExactlyInAnyOrder("first", "second", "second");
    assertThat(listener.getSkippedTests())
        .hasSize(2)
        .allSatisfy(
            result -> {
              assertThat(result.getParameters()).containsExactly("first");
              assertThat(result.wasRetried()).isFalse();
            });
  }

  @Test
  public void aFailureThatPassesOnRetryDoesNotCancelInvocations() throws IOException {
    TestListenerAdapter listener = run("retried", false);
    assertThat(listener.getFailedTests()).isEmpty();
    assertThat(listener.getPassedTests()).hasSize(4);
    assertThat(listener.getSkippedTests())
        .singleElement()
        .satisfies(
            result -> {
              assertThat(result.wasRetried()).isTrue();
              PooledInvocationSample sample = (PooledInvocationSample) result.getInstance();
              assertThat(sample.starts.get()).isEqualTo(5);
            });
  }

  @DataProvider
  public Object[][] successPercentageOptions() {
    return new Object[][] {{false, 3, 0}, {true, 1, 2}};
  }

  @Test(dataProvider = "successPercentageOptions")
  public void skippedInvocationsDoNotChangeTheSuccessPercentageStatus(
      boolean global, int passed, int skipped) throws IOException {
    TestListenerAdapter listener = run("toleratesOneFailure", global);
    assertThat(listener.getFailedTests()).isEmpty();
    assertThat(listener.getFailedButWithinSuccessPercentageTests())
        .singleElement()
        .satisfies(
            result ->
                assertThat(result.getStatus()).isEqualTo(ITestResult.SUCCESS_PERCENTAGE_FAILURE));
    assertThat(listener.getPassedTests()).hasSize(passed);
    assertThat(listener.getSkippedTests()).hasSize(skipped);
  }

  @DataProvider
  public Object[][] listenerOptions() {
    return new Object[][] {{"annotated", false, 3, 0}, {"toleratesOneFailure", true, 2, 1}};
  }

  @Test(dataProvider = "listenerOptions")
  public void aListenerFailureDoesNotLoseAnInvocationResult(
      String method, boolean global, int failed, int tolerated) throws IOException {
    PooledListener listener = new PooledListener(true);
    run(method, global, listener);
    assertThat(listener.starts.get()).isEqualTo(4);
    assertThat(listener.getPassedTests()).hasSize(1);
    assertThat(listener.getFailedTests())
        .hasSize(failed)
        .filteredOn(result -> result.getThrowable() instanceof IllegalArgumentException)
        .hasSize(2)
        .allSatisfy(
            result -> {
              assertThat(result.getThrowable()).hasMessage("start listener failed");
              assertThat(result.getAttribute("start")).isEqualTo(method);
            });
    assertThat(listener.getFailedButWithinSuccessPercentageTests()).hasSize(tolerated);
    assertThat(listener.getSkippedTests()).isEmpty();
    assertThat(listener.otherReporterResults.get()).isZero();
  }

  private static TestListenerAdapter run(String method, boolean global) throws IOException {
    PooledListener listener = new PooledListener(false);
    run(method, global, listener);
    assertThat(listener.otherReporterResults.get()).isZero();
    return listener;
  }

  private static void run(String method, boolean global, PooledListener listener)
      throws IOException {
    XmlSuite suite = new XmlSuite();
    XmlClass sample = new XmlClass(PooledInvocationSample.class);
    sample.setIncludedMethods(List.of(new XmlInclude(method)));
    new XmlTest(suite).setXmlClasses(List.of(sample));
    TestNG testng = new TestNG(false);
    testng.setOutputDirectory(TestHelper.createRandomDirectory().toString());
    testng.setXmlSuites(List.of(suite));
    testng.setSkipFailedInvocationCounts(global);
    testng.addListener(listener);
    testng.run();

    ITestContext context = listener.getTestContexts().get(0);
    assertThat(context.getPassedTests().getAllResults())
        .containsExactlyInAnyOrderElementsOf(listener.getPassedTests());
    assertThat(context.getFailedTests().getAllResults())
        .containsExactlyInAnyOrderElementsOf(listener.getFailedTests());
    assertThat(context.getFailedButWithinSuccessPercentageTests().getAllResults())
        .containsExactlyInAnyOrderElementsOf(listener.getFailedButWithinSuccessPercentageTests());
    assertThat(context.getSkippedTests().getAllResults())
        .containsExactlyInAnyOrderElementsOf(listener.getSkippedTests());
    assertThat(context.getAllTestMethods())
        .allSatisfy(invoked -> assertThat(invoked.getMethodName()).isEqualTo(method));
  }

  private static class PooledListener extends TestListenerAdapter {
    private final boolean failAfterFirstFailure;
    private final AtomicInteger starts = new AtomicInteger();
    private final AtomicInteger otherReporterResults = new AtomicInteger();
    private volatile boolean failed;

    PooledListener(boolean failAfterFirstFailure) {
      this.failAfterFirstFailure = failAfterFirstFailure;
    }

    @Override
    public void onTestStart(ITestResult result) {
      starts.incrementAndGet();
      checkReporter(result);
      if (failAfterFirstFailure && failed) {
        result.setAttribute("start", result.getName());
        throw new IllegalArgumentException("start listener failed");
      }
    }

    @Override
    public void onTestFailure(ITestResult result) {
      super.onTestFailure(result);
      failed(result);
    }

    @Override
    public void onTestFailedButWithinSuccessPercentage(ITestResult result) {
      super.onTestFailedButWithinSuccessPercentage(result);
      failed(result);
    }

    private void failed(ITestResult result) {
      checkReporter(result);
      failed = true;
      ((PooledInvocationSample) result.getInstance()).releaseInFlightInvocation();
    }

    @SuppressWarnings("ReferenceEquality") // The callback must expose the same result object.
    private void checkReporter(ITestResult result) {
      if (Reporter.getCurrentTestResult() != result) {
        otherReporterResults.incrementAndGet();
      }
    }
  }
}
