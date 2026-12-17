package org.testng.invocationcount.samples.issue3804;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.testng.IRetryAnalyzer;
import org.testng.ITestResult;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/** Holds the first two invocations in the test body when the first one fails. */
public class PooledInvocationSample {
  private final CountDownLatch bothRunning = new CountDownLatch(2);
  private final CountDownLatch failureReported = new CountDownLatch(1);
  public final AtomicInteger starts = new AtomicInteger();
  public final AtomicInteger setups = new AtomicInteger();
  public final AtomicInteger teardowns = new AtomicInteger();
  public final AtomicInteger laterRows = new AtomicInteger();

  @BeforeMethod
  public void beforeEach() {
    setups.incrementAndGet();
  }

  @AfterMethod
  public void afterEach() {
    teardowns.incrementAndGet();
  }

  @Test(invocationCount = 4, threadPoolSize = 2)
  public void pooled() throws InterruptedException {
    runOne();
  }

  @Test(invocationCount = 4, threadPoolSize = 2, skipFailedInvocations = true)
  public void annotated() throws InterruptedException {
    runOne();
  }

  @DataProvider
  public Object[][] rows() {
    return new Object[][] {{"first"}, {"second"}};
  }

  @Test(
      invocationCount = 4,
      threadPoolSize = 2,
      skipFailedInvocations = true,
      dataProvider = "rows")
  public void pooledRows(String row) throws InterruptedException {
    if ("first".equals(row)) {
      runOne();
    } else {
      laterRows.incrementAndGet();
    }
  }

  @DataProvider(parallel = true)
  public Object[][] parallelRows() {
    return rows();
  }

  @Test(
      invocationCount = 4,
      threadPoolSize = 2,
      skipFailedInvocations = true,
      dataProvider = "parallelRows")
  public void pooledParallelRows(String row) throws InterruptedException {
    pooledRows(row);
  }

  @Test(invocationCount = 4, threadPoolSize = 2, successPercentage = 75)
  public void toleratesOneFailure() throws InterruptedException {
    runOne();
  }

  @Test(
      invocationCount = 4,
      threadPoolSize = 2,
      skipFailedInvocations = true,
      retryAnalyzer = RetryOnce.class)
  public void retried() {
    if (starts.incrementAndGet() == 1) {
      throw new IllegalStateException("first attempt failed");
    }
  }

  public static class RetryOnce implements IRetryAnalyzer {
    private boolean retried;

    @Override
    public boolean retry(ITestResult result) {
      if (retried) {
        return false;
      }
      retried = true;
      return true;
    }
  }

  public void releaseInFlightInvocation() {
    failureReported.countDown();
  }

  private void runOne() throws InterruptedException {
    int invocation = starts.incrementAndGet();
    if (invocation <= 2) {
      bothRunning.countDown();
      await(bothRunning);
    }
    if (invocation == 1) {
      throw new IllegalStateException("first invocation failed");
    }
    if (invocation == 2) {
      await(failureReported);
    }
  }

  private static void await(CountDownLatch latch) throws InterruptedException {
    if (!latch.await(10, TimeUnit.SECONDS)) {
      throw new AssertionError("the other invocation did not reach the latch");
    }
  }
}
