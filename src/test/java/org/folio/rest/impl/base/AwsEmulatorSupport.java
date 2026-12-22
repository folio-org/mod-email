package org.folio.rest.impl.base;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.apache.commons.lang3.RandomStringUtils;
import org.awaitility.Awaitility;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sesv2.SesV2Client;

/**
 * Starts the AWS Emulator in a Testcontainers container and points the AWS SDK of the module under
 * test (which runs in the test JVM) to it through SDK-standard system properties.
 *
 * <p>
 * The properties must be set before the first SES call in the JVM, because the module creates its
 * SES client lazily and caches it per tenant. {@link #stop()} restores the previous value of every
 * property set by {@link #start()} (or clears it when it was not set).
 *
 * <p>
 * The emulator RPM is pinned in {@code src/test/resources/aws-emulator/Dockerfile}
 * ({@code EMULATOR_VERSION}, URL shape
 * {@code .../LTS/aws-emulator-<version>-1-<arch>.rpm}, published versions are listed in
 * {@code .../LTS/versions.json}). Pinning is necessary: the unversioned {@code LTS/latest} package
 * (1.0.603) no longer verifies a domain identity without real DNS records, which the tests rely on.
 * Remaining risk: AWS publishes security fixes only in the latest release and may remove old
 * versions, in which case the image build fails with an HTTP error on the RPM download.
 *
 * <p>
 * {@link ImageFromDockerfile} runs a {@code docker build} on every start; Docker's layer cache
 * is reused when the Dockerfile and build arguments are unchanged, so the RPM is normally not
 * downloaded again (the ADD of a URL is revalidated by the builder and may be re-fetched).
 */
public final class AwsEmulatorSupport {

  private static final String IMAGE_NAME = "folio/aws-emulator-test";
  private static final String DOCKERFILE = "aws-emulator/Dockerfile";
  private static final int PORT = 9297;
  private static final String CERT_PATH = "/home/emulator/.aws/emulator/9297/ca.pem";
  private static final String REGION = "us-east-1";
  private static final Duration IDENTITY_TIMEOUT = Duration.ofSeconds(30);

  private static final Map<String, String> PREVIOUS_VALUES = new HashMap<>();

  private static GenericContainer<?> container;
  private static SdkHttpClient adminHttpClient;
  private static SesV2Client adminClient;
  private static Path trustStoreFile;
  private static String endpoint;

  private AwsEmulatorSupport() {
  }

  /**
   * Starts the emulator and sets the system properties of the AWS SDK and of the JVM trust store.
   */
  public static synchronized void start() {
    if (container != null) {
      return;
    }
    var image = new ImageFromDockerfile(IMAGE_NAME, false)
      .withFileFromClasspath("Dockerfile", DOCKERFILE)
      .withBuildArg("RPM_ARCH", rpmArch());
    var started = new GenericContainer<>(image)
      .withCommand("--auth", "off", "--telemetry", "off", "--idle-timeout", "3600")
      .withExposedPorts(PORT)
      .waitingFor(Wait.forLogMessage(".*emulator server information.*", 1)
        .withStartupTimeout(Duration.ofMinutes(5)));
    // assigned before start() so that stop() also cleans up a container whose start failed
    container = started;
    try {
      started.start();
      endpoint = "https://127.0.0.1:" + started.getMappedPort(PORT);
      var password = UUID.randomUUID().toString();
      trustStoreFile = buildTrustStore(started, password);
      setProperty("aws.endpointUrl", endpoint);
      setProperty("aws.region", REGION);
      setProperty("aws.accessKeyId", "test");
      setProperty("aws.secretAccessKey", "test");
      setProperty("javax.net.ssl.trustStore", trustStoreFile.toString());
      setProperty("javax.net.ssl.trustStoreType", "PKCS12");
      setProperty("javax.net.ssl.trustStorePassword", password);
      adminHttpClient = Apache5HttpClient.builder().build();
      adminClient = SesV2Client.builder()
        .httpClient(adminHttpClient)
        .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
        .region(Region.of(REGION))
        .endpointOverride(URI.create(endpoint))
        .build();
    } catch (Exception e) {
      stop();
      throw new IllegalStateException("Cannot start or configure the AWS Emulator", e);
    }
  }

  /**
   * Restores the system properties changed by {@link #start()} and stops the container.
   */
  public static synchronized void stop() {
    PREVIOUS_VALUES.forEach((key, previous) -> {
      if (previous == null) {
        System.clearProperty(key);
      } else {
        System.setProperty(key, previous);
      }
    });
    PREVIOUS_VALUES.clear();
    if (adminClient != null) {
      adminClient.close();
      adminClient = null;
    }
    if (adminHttpClient != null) {
      // the SDK does not close an HTTP client that was passed to the builder
      adminHttpClient.close();
      adminHttpClient = null;
    }
    if (container != null) {
      container.stop();
      container = null;
    }
    if (trustStoreFile != null) {
      try {
        Files.deleteIfExists(trustStoreFile);
      } catch (IOException e) {
        trustStoreFile.toFile().deleteOnExit();
      }
      trustStoreFile = null;
    }
    endpoint = null;
  }

  public static String endpoint() {
    return endpoint;
  }

  public static SesV2Client adminClient() {
    return adminClient;
  }

  /**
   * Creates a random domain identity and waits until it is verified for sending (the pinned
   * emulator version verifies a domain within seconds without DNS records).
   *
   * @return the verified domain name
   */
  public static String createVerifiedDomain() {
    var domain = randomDomain();
    verifyDomain(domain);
    return domain;
  }

  /**
   * Returns a random domain name that is not registered as an identity.
   */
  public static String randomDomain() {
    return "ses-" + RandomStringUtils.insecure().nextAlphanumeric(10).toLowerCase(Locale.ROOT)
      + ".example.net";
  }

  /**
   * Creates a domain identity and waits until it is verified for sending.
   *
   * @param domain the domain name
   */
  public static void verifyDomain(String domain) {
    adminClient.createEmailIdentity(b -> b.emailIdentity(domain));
    Awaitility.await()
      .atMost(IDENTITY_TIMEOUT)
      .pollInterval(Duration.ofMillis(500))
      .ignoreExceptions()
      .until(() -> Boolean.TRUE.equals(
        adminClient.getEmailIdentity(b -> b.emailIdentity(domain)).verifiedForSendingStatus()));
  }

  public static void createConfigurationSet(String name) {
    adminClient.createConfigurationSet(b -> b.configurationSetName(name));
  }

  private static void setProperty(String key, String value) {
    PREVIOUS_VALUES.putIfAbsent(key, System.getProperty(key));
    System.setProperty(key, value);
  }

  private static String rpmArch() {
    var arch = System.getProperty("os.arch", "");
    return "aarch64".equals(arch) || "arm64".equals(arch) ? "aarch64" : "x86_64";
  }

  /**
   * Builds a PKCS12 trust store with the JDK default CAs plus the certificate of the emulator
   * (generated at every container start). The emulator trust store alone would break other HTTPS
   * clients in the same JVM.
   */
  private static Path buildTrustStore(GenericContainer<?> emulator, String password) throws Exception {
    X509Certificate emulatorCert = emulator.copyFileFromContainer(CERT_PATH, AwsEmulatorSupport::readCertificate);

    var cacerts = Path.of(System.getProperty("java.home"), "lib", "security", "cacerts");
    var keyStore = KeyStore.getInstance(cacerts.toFile(), "changeit".toCharArray());
    var target = KeyStore.getInstance("PKCS12");
    target.load(null, null);
    var aliases = keyStore.aliases();
    while (aliases.hasMoreElements()) {
      var alias = aliases.nextElement();
      if (keyStore.isCertificateEntry(alias)) {
        target.setCertificateEntry(alias, keyStore.getCertificate(alias));
      }
    }
    target.setCertificateEntry("aws-emulator", emulatorCert);

    var file = Files.createTempFile("aws-emulator-truststore", ".p12");
    try (OutputStream out = Files.newOutputStream(file)) {
      target.store(out, password.toCharArray());
    }
    return file;
  }

  private static X509Certificate readCertificate(InputStream in) throws IOException {
    try {
      return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
    } catch (Exception e) {
      throw new IOException("Cannot read the AWS Emulator certificate", e);
    }
  }
}
