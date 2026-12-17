package org.folio.rest.impl;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.folio.rest.jaxrs.model.EmailEntity.Status.DELIVERED;
import static org.folio.rest.jaxrs.model.EmailEntity.Status.FAILURE;
import static org.folio.util.StubUtils.buildWiserEmailSettings;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.assertTrue;

import java.util.Base64;
import java.util.List;
import java.util.UUID;

import javax.ws.rs.core.MediaType;

import org.apache.commons.lang3.RandomStringUtils;
import org.apache.http.HttpStatus;
import org.awaitility.Awaitility;
import org.folio.rest.impl.base.AbstractAPITest;
import org.folio.rest.impl.base.AwsEmulatorSupport;
import org.folio.rest.jaxrs.model.Attachment;
import org.folio.rest.jaxrs.model.EmailEntity;
import org.folio.rest.jaxrs.model.EmailEntity.Status;
import org.folio.rest.jaxrs.model.EmailEntries;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import io.restassured.response.Response;
import io.vertx.core.json.JsonObject;

/**
 * Runs the real module code (in the test JVM) against the AWS Emulator in a Testcontainers
 * container. See {@link AwsEmulatorSupport} for how the SDK is pointed to the emulator.
 */
public class SesSendingEmailTest extends AbstractAPITest {

  private static final String SIMULATOR_SUCCESS = "success@simulator.amazonses.com";
  private static final String PATH_RETRY_FAILED_EMAILS = "/delayedTask/retryFailedEmails";
  private static final String NOT_VERIFIED = "Email address is not verified";
  private static final String SES_CONFIGURATION_NOT_FOUND =
    "SES delivery channel is selected but 'ses-configuration' setting is not found";

  private static String verifiedDomain;

  @BeforeClass
  public static void startEmulator() {
    // runs after AbstractAPITest.setUpClass (superclass @BeforeClass methods run first), and
    // before any email is sent, which is required: the SES client is built lazily from the properties
    AwsEmulatorSupport.start();
    verifiedDomain = AwsEmulatorSupport.createVerifiedDomain();
  }

  @AfterClass
  public static void stopEmulator() {
    AwsEmulatorSupport.stop();
  }

  @Test
  public void shouldDeliverThroughSes() {
    String bccAddress = "success+bcc@simulator.amazonses.com";
    postSesConfiguration(sesConfiguration()
      .put("identities", List.of(new JsonObject().put("address", bccAddress).put("name", "Bcc Recipient"))));
    postDeliveryChannel("SES");

    var email = buildEmail(sender(verifiedDomain))
      .withBcc(List.of(bccAddress))
      .withAttachments(List.of(new Attachment()
        .withName("hello.txt")
        .withContentType("text/plain")
        .withData(Base64.getEncoder().encodeToString("hello attachment".getBytes()))));

    sendEmail(email).then()
      .statusCode(HttpStatus.SC_OK)
      .body(is("The message has been delivered to " + SIMULATOR_SUCCESS));

    var stored = getStoredEmail(email.getNotificationId());
    assertEquals(DELIVERED, stored.getStatus());
    assertEquals("The message has been delivered to " + SIMULATOR_SUCCESS, stored.getMessage());
    assertThat(getEnvelopeReceiversOnWiserServer(), is(empty()));
  }

  @Test
  public void shouldDeliverWhenFromIdentityHasDisplayName() {
    String from = sender(verifiedDomain);
    postSesConfiguration(sesConfiguration()
      .put("identities", List.of(new JsonObject().put("address", from).put("name", "Library Notices"))));
    postDeliveryChannel("SES");

    var email = buildEmail(from);

    sendEmail(email).then()
      .statusCode(HttpStatus.SC_OK)
      .body(is("The message has been delivered to " + SIMULATOR_SUCCESS));

    var stored = getStoredEmail(email.getNotificationId());
    assertEquals(DELIVERED, stored.getStatus());
    assertEquals(from, stored.getFrom());
  }

  @Test
  public void shouldUseDefaultFromOfSesConfiguration() {
    postSesConfiguration(sesConfiguration().put("from", sender(verifiedDomain)));
    postDeliveryChannel("SES");

    var email = buildEmail(null);

    sendEmail(email).then()
      .statusCode(HttpStatus.SC_OK)
      .body(is("The message has been delivered to " + SIMULATOR_SUCCESS));

    var stored = getStoredEmail(email.getNotificationId());
    assertEquals(DELIVERED, stored.getStatus());
    assertEquals(sender(verifiedDomain), stored.getFrom());
  }

  @Test
  public void shouldFailWhenThereIsNoSenderAnywhere() {
    postSesConfiguration(sesConfiguration());
    postDeliveryChannel("SES");

    var email = buildEmail(null);

    sendEmail(email).then()
      .statusCode(HttpStatus.SC_OK)
      .body(containsString("'from' address is not specified"));

    var stored = getStoredEmail(email.getNotificationId());
    assertEquals(FAILURE, stored.getStatus());
    assertThat(stored.getMessage(), containsString("'from' address is not specified"));
  }

  @Test
  public void shouldFailWhenSenderIsNotVerified() {
    postSesConfiguration(sesConfiguration());
    postDeliveryChannel("SES");

    var email = buildEmail(sender(AwsEmulatorSupport.randomDomain()));

    sendEmail(email).then()
      .statusCode(HttpStatus.SC_OK)
      .body(containsString(NOT_VERIFIED));

    var stored = getStoredEmail(email.getNotificationId());
    assertEquals(FAILURE, stored.getStatus());
    assertTrue(stored.getShouldRetry());
    assertEquals(Integer.valueOf(1), stored.getAttemptCount());
    assertThat(stored.getMessage(), containsString(NOT_VERIFIED));
  }

  @Test
  public void shouldFailWhenSesConfigurationIsMissing() {
    postDeliveryChannel("SES");

    var email = buildEmail(sender(verifiedDomain));

    sendEmail(email).then()
      .statusCode(HttpStatus.SC_BAD_REQUEST)
      .body(containsString(SES_CONFIGURATION_NOT_FOUND));

    var stored = getStoredEmail(email.getNotificationId());
    assertEquals(FAILURE, stored.getStatus());
    // AbstractEmail.handleFailure wraps every failure message (SMTP included) with this prefix
    assertEquals("Error in the 'mod-email' module, the module didn't send email | message: "
      + SES_CONFIGURATION_NOT_FOUND, stored.getMessage());
  }

  @Test
  public void shouldDeliverAfterSenderGetsVerified() {
    postSesConfiguration(sesConfiguration());
    postDeliveryChannel("SES");

    String domain = AwsEmulatorSupport.randomDomain();
    var email = buildEmail(sender(domain));
    sendEmail(email).then()
      .statusCode(HttpStatus.SC_OK)
      .body(containsString(NOT_VERIFIED));
    assertEquals(FAILURE, getStoredEmail(email.getNotificationId()).getStatus());

    AwsEmulatorSupport.verifyDomain(domain);
    var stored = runRetryJobAndWaitFor(email.getNotificationId(), DELIVERED, 2);

    assertFalse(stored.getShouldRetry());
    assertEquals("The message has been delivered to " + SIMULATOR_SUCCESS, stored.getMessage());
  }

  @Test
  public void shouldUseCurrentChannelOnRetry() throws Exception {
    postSesConfiguration(sesConfiguration());
    String channelSettingId = postDeliveryChannel("SES");

    var email = buildEmail(sender(AwsEmulatorSupport.randomDomain()))
      .withTo(String.format(ADDRESS_TEMPLATE, RandomStringUtils.insecure().nextAlphabetic(5)));
    sendEmail(email).then()
      .statusCode(HttpStatus.SC_OK)
      .body(containsString(NOT_VERIFIED));
    assertEquals(FAILURE, getStoredEmail(email.getNotificationId()).getStatus());

    post(REST_PATH_MAIL_SETTINGS, buildWiserEmailSettings().encodePrettily())
      .then().statusCode(HttpStatus.SC_CREATED);
    putDeliveryChannel(channelSettingId, "SMTP");

    var stored = runRetryJobAndWaitFor(email.getNotificationId(), DELIVERED, 2);

    assertThat(stored.getMessage(), containsString("The message has been delivered"));
    var wiserMessage = findMessageOnWiserServerByFromAddress(email.getFrom());
    assertEquals(email.getHeader(), wiserMessage.getMimeMessage().getSubject());
  }

  @Test
  public void shouldAcceptExistingConfigurationSet() {
    String configurationSet = "cs-" + RandomStringUtils.insecure().nextAlphanumeric(8);
    AwsEmulatorSupport.createConfigurationSet(configurationSet);
    postSesConfiguration(sesConfiguration().put("configurationSetName", configurationSet));
    postDeliveryChannel("SES");

    var email = buildEmail(sender(verifiedDomain));
    sendEmail(email).then()
      .statusCode(HttpStatus.SC_OK)
      .body(is("The message has been delivered to " + SIMULATOR_SUCCESS));

    assertEquals(DELIVERED, getStoredEmail(email.getNotificationId()).getStatus());
  }

  @Test
  public void shouldFailForMissingConfigurationSet() {
    postSesConfiguration(sesConfiguration()
      .put("configurationSetName", "missing-" + RandomStringUtils.insecure().nextAlphanumeric(8)));
    postDeliveryChannel("SES");

    var email = buildEmail(sender(verifiedDomain));
    sendEmail(email).then().statusCode(HttpStatus.SC_OK);

    var stored = getStoredEmail(email.getNotificationId());
    assertEquals(FAILURE, stored.getStatus());
    assertTrue(stored.getShouldRetry());
    assertThat(stored.getMessage(), containsString("does not exist"));
  }

  @Test
  public void shouldSwitchBackToSmtp() {
    postSesConfiguration(sesConfiguration());
    String channelSettingId = postDeliveryChannel("SES");

    var sesEmail = buildEmail(sender(verifiedDomain));
    sendEmail(sesEmail).then().statusCode(HttpStatus.SC_OK);
    assertEquals(DELIVERED, getStoredEmail(sesEmail.getNotificationId()).getStatus());
    assertThat(getEnvelopeReceiversOnWiserServer(), is(empty()));

    post(REST_PATH_MAIL_SETTINGS, buildWiserEmailSettings().encodePrettily())
      .then().statusCode(HttpStatus.SC_CREATED);
    putDeliveryChannel(channelSettingId, "SMTP");

    var smtpEmail = buildEmail(String.format(ADDRESS_TEMPLATE, RandomStringUtils.insecure().nextAlphabetic(7)))
      .withTo(String.format(ADDRESS_TEMPLATE, RandomStringUtils.insecure().nextAlphabetic(5)));
    sendEmail(smtpEmail).then().statusCode(HttpStatus.SC_OK);

    assertEquals(DELIVERED, getStoredEmail(smtpEmail.getNotificationId()).getStatus());
    assertThat(getEnvelopeReceiversOnWiserServer(), hasSize(1));
    findMessageOnWiserServerByFromAddress(smtpEmail.getFrom());
  }

  @Test
  public void shouldFallBackToSmtpWhenDeliveryChannelSettingIsDeleted() {
    postSesConfiguration(sesConfiguration());
    String channelSettingId = postDeliveryChannel("SES");
    post(REST_PATH_MAIL_SETTINGS, buildWiserEmailSettings().encodePrettily())
      .then().statusCode(HttpStatus.SC_CREATED);

    delete(REST_PATH_MAIL_SETTINGS + "/" + channelSettingId)
      .then().statusCode(HttpStatus.SC_NO_CONTENT);

    var email = buildEmail(String.format(ADDRESS_TEMPLATE, RandomStringUtils.insecure().nextAlphabetic(7)))
      .withTo(String.format(ADDRESS_TEMPLATE, RandomStringUtils.insecure().nextAlphabetic(5)));
    sendEmail(email).then().statusCode(HttpStatus.SC_OK);

    assertEquals(DELIVERED, getStoredEmail(email.getNotificationId()).getStatus());
    assertThat(getEnvelopeReceiversOnWiserServer(), hasSize(1));
  }

  private static JsonObject sesConfiguration() {
    return new JsonObject().put("region", "us-east-1");
  }

  private static String sender(String domain) {
    return "noreply@" + domain;
  }

  private static EmailEntity buildEmail(String from) {
    return new EmailEntity()
      .withNotificationId(UUID.randomUUID().toString())
      .withTo(SIMULATOR_SUCCESS)
      .withFrom(from)
      .withHeader("SES integration test")
      .withBody("Test text for the message.")
      .withOutputFormat(MediaType.TEXT_PLAIN);
  }

  private void postSesConfiguration(JsonObject value) {
    post(REST_PATH_MAIL_SETTINGS, setting("ses-configuration", value, UUID.randomUUID().toString())
      .encodePrettily())
      .then().statusCode(HttpStatus.SC_CREATED);
  }

  private String postDeliveryChannel(String channel) {
    String id = UUID.randomUUID().toString();
    post(REST_PATH_MAIL_SETTINGS,
      setting("delivery-channel", new JsonObject().put("channel", channel), id).encodePrettily())
      .then().statusCode(HttpStatus.SC_CREATED);
    return id;
  }

  private void putDeliveryChannel(String id, String channel) {
    put(REST_PATH_MAIL_SETTINGS + "/" + id,
      setting("delivery-channel", new JsonObject().put("channel", channel), id).encodePrettily())
      .then().statusCode(HttpStatus.SC_NO_CONTENT);
  }

  private static JsonObject setting(String key, JsonObject value, String id) {
    return new JsonObject()
      .put("id", id)
      .put("key", key)
      .put("value", value)
      .put("scope", "mod-email")
      .put("_version", 1);
  }

  private EmailEntity getStoredEmail(String notificationId) {
    List<EmailEntity> emails = findEmails(notificationId);
    assertThat(emails, hasSize(1));
    return emails.get(0);
  }

  private List<EmailEntity> findEmails(String notificationId) {
    return getEmails("notificationId==" + notificationId)
      .then()
      .statusCode(HttpStatus.SC_OK)
      .extract()
      .body()
      .as(EmailEntries.class)
      .getEmailEntity();
  }

  private EmailEntity runRetryJobAndWaitFor(String notificationId, Status status, int attemptCount) {
    Response response = post(PATH_RETRY_FAILED_EMAILS);
    response.then().statusCode(HttpStatus.SC_ACCEPTED);

    return Awaitility.await()
      .atMost(30, SECONDS)
      .until(() -> findEmails(notificationId),
        emails -> emails.size() == 1
          && emails.get(0).getStatus() == status
          && emails.get(0).getAttemptCount() == attemptCount)
      .get(0);
  }
}
