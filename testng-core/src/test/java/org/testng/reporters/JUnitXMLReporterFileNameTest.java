package org.testng.reporters;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.testng.SkipException;
import org.testng.TestNG;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.testng.xml.XmlClass;
import org.testng.xml.XmlSuite;
import org.testng.xml.XmlTest;
import test.TestHelper;
import test.junitreports.TestsuiteXmlParser;
import test.simple.SimpleSample;

/** The files a shared JUnit XML listener writes across runs. */
public class JUnitXMLReporterFileNameTest {

  @DataProvider
  public Object[][] runs() {
    return new Object[][] {
      {new String[] {"T"}, new String[] {"T", "T0"}, "T"},
      {new String[] {"T", "T0"}, new String[] {"T"}, "T0"}
    };
  }

  @Test(dataProvider = "runs")
  public void eachReportKeepsItsFileWhenANumberedNameMatchesATestName(
      String[] first, String[] second, String ownerOfT0) throws IOException {
    Path output = TestHelper.createRandomDirectory();
    JUnitXMLReporter reporter = new JUnitXMLReporter();
    run(reporter, output, "S", first);
    run(reporter, output, "S", second);

    Path suite = output.resolve("S");
    assertThat(reportName(suite.resolve("T.xml"))).isEqualTo("T");
    assertThat(reportName(suite.resolve("T0.xml"))).isEqualTo(ownerOfT0);
    List<String> names = new ArrayList<>();
    try (DirectoryStream<Path> files = Files.newDirectoryStream(suite, "*.xml")) {
      for (Path file : files) {
        names.add(reportName(file));
      }
    }
    assertThat(names).containsExactlyInAnyOrder("T", "T", "T0");
  }

  @Test
  public void suiteAndTestNamesThatJoinToTheSameStringKeepTheirFileNames() throws IOException {
    Path output = TestHelper.createRandomDirectory();
    JUnitXMLReporter reporter = new JUnitXMLReporter();
    run(reporter, output, "ab", "c");
    run(reporter, output, "a", "bc", "c");

    assertThat(reportName(output.resolve("ab/c.xml"))).isEqualTo("c");
    assertThat(reportName(output.resolve("a/bc.xml"))).isEqualTo("bc");
    assertThat(reportName(output.resolve("a/c.xml"))).isEqualTo("c");
  }

  @Test
  public void twoPathsToTheSameOutputDirectoryShareTheFileNames() throws IOException {
    Path root = TestHelper.createRandomDirectory();
    Path output = Files.createDirectory(root.resolve("output"));
    Path alias;
    try {
      alias = Files.createSymbolicLink(root.resolve("alias"), output);
    } catch (FileSystemException | UnsupportedOperationException e) {
      throw new SkipException("Cannot create a symbolic link to the output directory", e);
    }
    JUnitXMLReporter reporter = new JUnitXMLReporter();
    run(reporter, output, "S", "T");
    run(reporter, alias, "S", "T");

    assertThat(reportName(output.resolve("S/T.xml"))).isEqualTo("T");
    assertThat(reportName(output.resolve("S/T0.xml"))).isEqualTo("T");
  }

  private static void run(
      JUnitXMLReporter reporter, Path output, String suiteName, String... testNames) {
    XmlSuite suite = new XmlSuite();
    suite.setName(suiteName);
    for (String name : testNames) {
      XmlTest test = new XmlTest(suite);
      test.setName(name);
      test.setXmlClasses(List.of(new XmlClass(SimpleSample.class)));
    }
    TestNG testng = new TestNG(false);
    testng.setOutputDirectory(output.toString());
    testng.setXmlSuites(List.of(suite));
    testng.addListener(reporter);
    testng.run();
    assertThat(testng.getStatus()).isZero();
  }

  private static String reportName(Path report) throws IOException {
    try (InputStream input = Files.newInputStream(report)) {
      return new TestsuiteXmlParser().parse(report.toString(), input, false).getName();
    }
  }
}
