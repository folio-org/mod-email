package org.folio.rest.impl;

import static org.apache.http.HttpStatus.SC_BAD_REQUEST;
import static org.apache.http.HttpStatus.SC_CREATED;
import static org.apache.http.HttpStatus.SC_NOT_FOUND;
import static org.apache.http.HttpStatus.SC_NO_CONTENT;
import static org.apache.http.HttpStatus.SC_OK;
import static org.apache.http.HttpStatus.SC_UNPROCESSABLE_ENTITY;
import static org.folio.matchers.JsonMatchers.matchesJson;
import static org.folio.util.StubUtils.buildIncorrectWiserSmtpConfiguration;
import static org.folio.util.StubUtils.buildSmtpConfiguration;
import static org.folio.util.StubUtils.initModConfigStub;
import static org.folio.rest.jaxrs.model.EmailEntity.Status.DELIVERED;
import static org.folio.util.EmailUtils.EMAIL_STATISTICS_TABLE_NAME;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import io.restassured.http.ContentType;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.folio.rest.impl.base.AbstractAPITest;
import org.folio.rest.jaxrs.model.Configurations;
import org.folio.rest.jaxrs.model.EmailEntity;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

public class EmailSettingsAPITest extends AbstractAPITest {

  private static final String CONFIG_ID = UUID.randomUUID().toString();

  @Test
  public void postEmailSettings_positive() {
    var emailSetting = buildValidEmailSettings();
    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, ignoredProperties()));
  }

  @Test
  public void postEmailSettings_settingWithSameIdCanBeCreatedOnce() {
    var emailSetting = buildValidEmailSettings();
    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, ignoredProperties()));

    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_BAD_REQUEST)
      .contentType(ContentType.TEXT)
      .body(startsWith("id value already exists in table settings"));
  }

  @Test
  public void postEmailSettings_settingWithSameKeyCanBeCreatedOnce() {
    var emailSetting = buildValidEmailSettings();
    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, List.of("id", "metadata")));

    var emailSetting2 = buildValidEmailSettings().put("id", UUID.randomUUID().toString());
    post(REST_PATH_MAIL_SETTINGS, emailSetting2.encodePrettily())
      .then()
      .statusCode(SC_BAD_REQUEST)
      .contentType(ContentType.TEXT)
      .body(is("lower(f_unaccent(jsonb ->> 'key'::text)) "
        + "value already exists in table settings: smtp-configuration"));
  }

  @Test
  public void postEmailSettings_positive_deliveryChannelSes() {
    var emailSetting = buildEmailSettings("delivery-channel", new JsonObject().put("channel", "SES"));
    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, ignoredProperties()));
  }

  @Test
  public void postEmailSettings_negative_deliveryChannelUnknown() {
    var emailSetting = buildEmailSettings("delivery-channel", new JsonObject().put("channel", "X"));
    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_UNPROCESSABLE_ENTITY)
      .contentType(ContentType.JSON)
      .body("errors[0].code", is("validation_error"));
  }

  @Test
  public void postEmailSettings_positive_sesConfiguration() {
    var emailSetting = buildEmailSettings("ses-configuration",
      new JsonObject().put("id", UUID.randomUUID().toString()).put("region", "us-east-1"));
    var expected = buildEmailSettings("ses-configuration", new JsonObject().put("region", "us-east-1"));
    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(expected, ignoredProperties()));

    get(emailSettingByIdPath(CONFIG_ID))
      .then()
      .statusCode(SC_OK)
      .contentType(ContentType.JSON)
      .body("value.region", is("us-east-1"))
      .body("value.id", is((String) null));
  }

  @Test
  public void postEmailSettings_negative_sesConfigurationDuplicateIdentities() {
    var identities = new JsonArray()
      .add(new JsonObject().put("address", "a@b.c").put("name", "First"))
      .add(new JsonObject().put("address", "a@b.c").put("name", "Second"));
    var emailSetting = buildEmailSettings("ses-configuration", new JsonObject().put("identities", identities));

    var expectedError = new JsonObject()
      .put("message", "Invalid value in setting")
      .put("code", "validation_error")
      .put("parameters", new JsonArray()
        .add(new JsonObject().put("key", "value.identities").put("value", "duplicate address: a@b.c")));
    var expectedErrors = new JsonObject().put("errors", new JsonArray(List.of(expectedError)));

    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_UNPROCESSABLE_ENTITY)
      .contentType(ContentType.JSON)
      .body(matchesJson(expectedErrors));
  }

  @Test
  public void postEmailSettings_negative_missingField() {
    var smtpConfiguration = buildSmtpConfiguration();
    smtpConfiguration.remove("host");
    var emailSetting = buildValidEmailSettings(CONFIG_ID, smtpConfiguration);

    var expectedError = new JsonObject()
      .put("message", "Invalid value in setting")
      .put("code", "validation_error")
      .put("parameters", new JsonArray()
        .add(new JsonObject().put("key", "value.host").put("value", "must not be null")));
    var expectedErrors = new JsonObject().put("errors", new JsonArray(List.of(expectedError)));

    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_UNPROCESSABLE_ENTITY)
      .contentType(ContentType.JSON)
      .body(matchesJson(expectedErrors));
  }

  @Test
  public void postEmailSettings_negative_unknowKeyIsRejected() {
    var emailSetting = buildValidEmailSettings().put("key", "new-smtp-configuration");

    var expectedError = new JsonObject()
      .put("message", "Key must be one of: [delivery-channel, ses-configuration, smtp-configuration]")
      .put("code", "validation_error")
      .put("parameters", new JsonArray()
        .add(new JsonObject().put("key", "key").put("value", "invalid value")));
    var expectedErrors = new JsonObject().put("errors", new JsonArray(List.of(expectedError)));

    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_UNPROCESSABLE_ENTITY)
      .contentType(ContentType.JSON)
      .body(matchesJson(expectedErrors));
  }

  @Test
  public void postEmailSettings_negative_withInvalidData() {
    JsonObject invalidEmailSetting = new JsonObject()
      .put("id", CONFIG_ID)
      .put("scope", "mod-email")
      .put("key", "smtp-configuration")
      .put("value", "test-value");

    var expectedError = new JsonObject()
      .put("message", "Invalid value in setting")
      .put("code", "validation_error")
      .put("parameters", new JsonArray()
        .add(new JsonObject().put("key", "value").put("value", "must be an object")));

    var expectedErrors = new JsonObject().put("errors", new JsonArray(List.of(expectedError)));

    post(REST_PATH_MAIL_SETTINGS, invalidEmailSetting.encodePrettily())
      .then()
      .contentType(ContentType.JSON)
      .statusCode(SC_UNPROCESSABLE_ENTITY)
      .body(matchesJson(expectedErrors));
  }

  @Test
  public void postEmailSettings_negative_withMissingScope() {
    JsonObject invalidEmailSetting = new JsonObject()
      .put("id", CONFIG_ID)
      .put("key", "smtp-configuration")
      .put("value", "test-value");

    var expectedError = new JsonObject()
      .put("message", "must not be null")
      .put("code", "jakarta.validation.constraints.NotNull.message")
      .put("type", "1")
      .put("parameters", new JsonArray()
        .add(new JsonObject().put("key", "scope").put("value", "null")));
    var expectedErrors = new JsonObject().put("errors", new JsonArray(List.of(expectedError)));

    post(REST_PATH_MAIL_SETTINGS, invalidEmailSetting.encodePrettily())
      .then()
      .contentType(ContentType.JSON)
      .statusCode(SC_UNPROCESSABLE_ENTITY)
      .body(matchesJson(expectedErrors));
  }

  @Test
  public void getEmailSettings_positive() {
    var emailSetting = buildValidEmailSettings();
    var createdSettingJsonString = post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, ignoredProperties()))
      .extract().body().asString();

    var postResponseJson = new JsonObject(createdSettingJsonString);
    var emailSettings = new JsonObject()
      .put("settings", List.of(toExpectedSummary(postResponseJson)))
      .put("totalRecords", 1);

    get(REST_PATH_MAIL_SETTINGS)
      .then()
      .statusCode(SC_OK)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSettings));
  }

  @Test
  public void getEmailSettings_positive_returnsSummaryWithoutServerSettings() {
    var value = buildSmtpConfiguration()
      .put("expirationHours", 12)
      .put("idleTimeout", 30)
      .put("connectTimeout", 10)
      .put("identities", List.of(new JsonObject()
        .put("address", "noreply@folio.org")
        .put("name", "Library")));
    var emailSetting = buildValidEmailSettings(UUID.randomUUID().toString(), value);
    var settingId = emailSetting.getString("id");
    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED);

    var collectionValue = new JsonObject(get(REST_PATH_MAIL_SETTINGS)
      .then()
      .statusCode(SC_OK)
      .contentType(ContentType.JSON)
      .extract().body().asString())
      .getJsonArray("settings")
      .getJsonObject(0)
      .getJsonObject("value");

    var expectedValue = new JsonObject()
      .put("from", value.getString("from"))
      .put("identities", value.getJsonArray("identities"))
      .put("emailHeaders", value.getJsonArray("emailHeaders"));
    assertThat(collectionValue.encode(), matchesJson(expectedValue));

    // the item GET still returns the complete configuration
    get(emailSettingByIdPath(settingId))
      .then()
      .statusCode(SC_OK)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, ignoredProperties()));
  }

  @Test
  public void getEmailSettings_negative_invalidCql() {
    get(REST_PATH_MAIL_SETTINGS + "?query=key==(")
      .then()
      .statusCode(SC_BAD_REQUEST)
      .contentType(ContentType.TEXT);
  }

  @Test
  public void getById_positive() {
    var emailSetting = buildValidEmailSettings();
    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, ignoredProperties()));

    var postResponseId = emailSetting.getString("id");

    get(emailSettingByIdPath(postResponseId))
      .then()
      .statusCode(SC_OK)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting.put("id", postResponseId), ignoredProperties()));
  }

  @Test
  public void getEmailSettings_positive_querying() {
    var emailSetting = buildValidEmailSettings();
    var createdSettingJsonString = post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, ignoredProperties()))
      .extract().body().asString();

    var settingsCollection = new JsonObject()
      .put("settings", List.of(toExpectedSummary(new JsonObject(createdSettingJsonString))))
      .put("totalRecords", 1);

    get(REST_PATH_MAIL_SETTINGS + "?query=scope==mod-email")
      .then()
      .statusCode(SC_OK)
      .contentType(ContentType.JSON)
      .body(matchesJson(settingsCollection));

    get(REST_PATH_MAIL_SETTINGS + "?query=key==smtp-configuration")
      .then()
      .statusCode(SC_OK)
      .contentType(ContentType.JSON)
      .body(matchesJson(settingsCollection));
  }

  @Test
  public void getById_negative_entityNotFound() {
    get(emailSettingByIdPath(UUID.randomUUID().toString()))
      .then()
      .statusCode(SC_NOT_FOUND)
      .contentType(ContentType.TEXT)
      .body(is("Not found"));
  }

  @Test
  public void putById_positive() {
    var emailSetting = buildValidEmailSettings();
    var postResponse = post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, ignoredProperties()))
      .extract().response();

    var postResponseId = new JsonObject(postResponse.body().asString()).getString("id");
    var newValue = emailSetting.getJsonObject("value").put("from", "updated-reply-to@folio.org");
    var emailSettingToPut = emailSetting.copy().put("value", newValue);

    put(emailSettingByIdPath(postResponseId), emailSettingToPut.encodePrettily())
      .then()
      .statusCode(SC_NO_CONTENT);

    get(emailSettingByIdPath(postResponseId))
      .then()
      .statusCode(SC_OK)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSettingToPut, List.of("_version", "metadata")));
  }

  @Test
  public void putById_negative_invalidKeyProvided() {
    var emailSetting = buildValidEmailSettings();
    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, ignoredProperties()))
      .extract().response();

    var emailSettingToPut = emailSetting.copy().put("key", "new-smtp-configuration");

    var expectedError = new JsonObject()
      .put("message", "Key must be one of: [delivery-channel, ses-configuration, smtp-configuration]")
      .put("code", "validation_error")
      .put("parameters", new JsonArray()
        .add(new JsonObject().put("key", "key").put("value", "invalid value")));
    var expectedErrors = new JsonObject().put("errors", new JsonArray(List.of(expectedError)));

    put(emailSettingByIdPath(CONFIG_ID), emailSettingToPut.encodePrettily())
      .then()
      .contentType(ContentType.JSON)
      .statusCode(SC_UNPROCESSABLE_ENTITY)
      .body(matchesJson(expectedErrors));
  }

  @Test
  public void putById_negative_invalidValueProvided() {
    var emailSetting = buildValidEmailSettings();
    var postResponse = post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, ignoredProperties()))
      .extract().response();

    var postResponseId = new JsonObject(postResponse.body().asString()).getString("id");
    var newValue = emailSetting.getJsonObject("value").copy();
    newValue.remove("host");
    var emailSettingToPut = emailSetting.copy().put("value", newValue);

    var expectedError = new JsonObject()
      .put("message", "Invalid value in setting")
      .put("code", "validation_error")
      .put("parameters", new JsonArray()
        .add(new JsonObject().put("key", "value.host").put("value", "must not be null")));
    var expectedErrors = new JsonObject().put("errors", new JsonArray(List.of(expectedError)));

    put(emailSettingByIdPath(postResponseId), emailSettingToPut.encodePrettily())
      .then()
      .statusCode(SC_UNPROCESSABLE_ENTITY)
      .contentType(ContentType.JSON)
      .body(matchesJson(expectedErrors));
  }

  @Test
  public void putById_negative_idPathParameterIsWrong() {
    var emailSetting = buildValidEmailSettings();
    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, List.of("id", "metadata")));

    var emailSettingToPut = emailSetting.copy().put("id", CONFIG_ID);
    var idPathParameter = UUID.randomUUID().toString();

    put(emailSettingByIdPath(idPathParameter),
      emailSettingToPut.encodePrettily())
      .then()
      .statusCode(SC_NOT_FOUND);
  }

  @Test
  public void putById_negative_prevEntityNotFound() {
    var emailSetting = buildValidEmailSettings();
    var emailSettingToPut = emailSetting.copy().put("id", CONFIG_ID);
    var idPathParameter = UUID.randomUUID().toString();

    put(emailSettingByIdPath(idPathParameter),
      emailSettingToPut.encodePrettily())
      .then()
      .statusCode(SC_NOT_FOUND);
  }

  @Test
  public void putById_negative_invalidDeliveryChannel() {
    var setting = buildEmailSettings("delivery-channel", new JsonObject().put("channel", "SES"));
    post(REST_PATH_MAIL_SETTINGS, setting.encodePrettily()).then().statusCode(SC_CREATED);

    var invalid = buildEmailSettings("delivery-channel", new JsonObject().put("channel", "PIGEON"));

    put(emailSettingByIdPath(CONFIG_ID), invalid.encodePrettily())
      .then()
      .statusCode(SC_UNPROCESSABLE_ENTITY)
      .contentType(ContentType.JSON);
  }

  @Test
  public void putById_negative_invalidSesConfiguration() {
    var setting = buildEmailSettings("ses-configuration", new JsonObject().put("region", "us-east-1"));
    post(REST_PATH_MAIL_SETTINGS, setting.encodePrettily()).then().statusCode(SC_CREATED);

    var invalid = buildEmailSettings("ses-configuration", new JsonObject().put("region", " "));

    put(emailSettingByIdPath(CONFIG_ID), invalid.encodePrettily())
      .then()
      .statusCode(SC_UNPROCESSABLE_ENTITY)
      .contentType(ContentType.JSON)
      .body("errors[0].parameters[0].key", is("value.region"));
  }

  @Test
  public void putById_positive_sesConfiguration() {
    var setting = buildEmailSettings("ses-configuration", new JsonObject().put("region", "us-east-1"));
    post(REST_PATH_MAIL_SETTINGS, setting.encodePrettily()).then().statusCode(SC_CREATED);

    var updated = buildEmailSettings("ses-configuration", new JsonObject().put("region", "eu-central-1"));

    put(emailSettingByIdPath(CONFIG_ID), updated.encodePrettily())
      .then()
      .statusCode(SC_NO_CONTENT);
    get(emailSettingByIdPath(CONFIG_ID))
      .then()
      .statusCode(SC_OK)
      .body("value.region", is("eu-central-1"));
  }

  @Test
  public void deleteById_positive() {
    var emailSetting = buildValidEmailSettings();
    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, List.of("id", "metadata")));

    delete(emailSettingByIdPath(CONFIG_ID)).then().statusCode(SC_NO_CONTENT);
    get(emailSettingByIdPath(CONFIG_ID)).then().statusCode(SC_NOT_FOUND);
  }

  @Test
  public void deleteById_negative_idPathParameterIsWrong() {
    var emailSetting = buildValidEmailSettings();

    post(REST_PATH_MAIL_SETTINGS, emailSetting.encodePrettily())
      .then()
      .statusCode(SC_CREATED)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, List.of("id", "metadata")));

    delete(emailSettingByIdPath(UUID.randomUUID().toString()))
      .then()
      .statusCode(SC_NOT_FOUND);

    get(emailSettingByIdPath(emailSetting.getString("id")))
      .then()
      .statusCode(SC_OK)
      .contentType(ContentType.JSON)
      .body(matchesJson(emailSetting, ignoredProperties()));
  }

  @Test
  public void deleteExpiredMessages_sesSelected_usesExpirationHoursOfSesConfiguration() {
    selectChannel("SES");
    storeSetting("ses-configuration", new JsonObject().put("region", "us-west-2").put("expirationHours", 1));
    // the SMTP value must be ignored while SES is the active channel
    storeSetting("smtp-configuration", buildSmtpConfiguration().put("expirationHours", 100));

    var oldEmail = storeDeliveredEmail(Instant.now().minus(Duration.ofHours(2)));
    var freshEmail = storeDeliveredEmail(Instant.now().minus(Duration.ofMinutes(5)));

    deleteExpiredMessages();

    assertRemainingDeliveredEmails(freshEmail, oldEmail);
  }

  @Test
  public void deleteExpiredMessages_smtpSelected_usesExpirationHoursOfSmtpConfiguration() {
    selectChannel("SMTP");
    storeSetting("smtp-configuration", buildSmtpConfiguration().put("expirationHours", 1));
    // the SES value must be ignored while SMTP is the active channel
    storeSetting("ses-configuration", new JsonObject().put("region", "us-west-2").put("expirationHours", 100));

    var oldEmail = storeDeliveredEmail(Instant.now().minus(Duration.ofHours(2)));
    var freshEmail = storeDeliveredEmail(Instant.now().minus(Duration.ofMinutes(5)));

    deleteExpiredMessages();

    assertRemainingDeliveredEmails(freshEmail, oldEmail);
  }

  @Test
  public void deleteExpiredMessages_sesSelectedWithoutSesConfiguration_usesDefaultExpiration() {
    selectChannel("SES");
    // the SMTP value must not be used as a fallback
    storeSetting("smtp-configuration", buildSmtpConfiguration().put("expirationHours", 1));

    var email = storeDeliveredEmail(Instant.now().minus(Duration.ofHours(2)));

    deleteExpiredMessages();

    var remaining = getDeliveredEmails();
    assertEquals(1, remaining.size());
    assertEquals(email.getId(), remaining.getFirst().getId());
  }

  @Test
  public void deleteExpiredMessages_noConfigurationAtAll_usesDefaultExpiration() {
    // no local smtp-configuration: the lookup also tries to migrate it from mod-configuration
    initModConfigStub(userMockServer.port(), new Configurations().withTotalRecords(0));

    var email = storeDeliveredEmail(Instant.now().minus(Duration.ofHours(2)));

    deleteExpiredMessages();

    var remaining = getDeliveredEmails();
    assertEquals(1, remaining.size());
    assertEquals(email.getId(), remaining.getFirst().getId());
  }

  private void selectChannel(String channel) {
    storeSetting("delivery-channel", new JsonObject().put("channel", channel));
  }

  private void storeSetting(String key, JsonObject value) {
    post(REST_PATH_MAIL_SETTINGS, buildEmailSettings(key, value, UUID.randomUUID().toString()).encodePrettily())
      .then().statusCode(SC_CREATED);
  }

  private void deleteExpiredMessages() {
    deleteEmailByDateAndStatus("", "")
      .then()
      .statusCode(SC_NO_CONTENT);
  }

  private List<EmailEntity> getDeliveredEmails() {
    return convertEntriesToJson(getEmails(DELIVERED).then().statusCode(SC_OK)
      .extract().response()).getEmailEntity();
  }

  private void assertRemainingDeliveredEmails(EmailEntity expectedKept, EmailEntity expectedDeleted) {
    var remaining = getDeliveredEmails();
    assertEquals(1, remaining.size());
    assertEquals(expectedKept.getId(), remaining.getFirst().getId());
    assertTrue(remaining.stream().noneMatch(e -> e.getId().equals(expectedDeleted.getId())));
  }

  private EmailEntity storeDeliveredEmail(Instant date) {
    var email = new EmailEntity()
      .withId(UUID.randomUUID().toString())
      .withNotificationId("1")
      .withTo("recipient@folio.org")
      .withFrom("sender@folio.org")
      .withHeader("Subject")
      .withBody("Body")
      .withOutputFormat("text/plain")
      .withStatus(DELIVERED)
      .withMessage("The message has been delivered")
      .withDate(Date.from(date));
    postgresClient.save(EMAIL_STATISTICS_TABLE_NAME, email.getId(), email)
      .toCompletionStage().toCompletableFuture().join();
    return email;
  }

  private static String emailSettingByIdPath(String id) {
    return REST_PATH_MAIL_SETTINGS + "/" + id;
  }

  /**
   * The collection GET returns only the sender side of the SMTP configuration and no
   * {@code _version}.
   */
  private static JsonObject toExpectedSummary(JsonObject setting) {
    var value = setting.getJsonObject("value");
    var summaryValue = new JsonObject();
    for (var field : List.of("id", "from", "identities", "emailHeaders", "metadata")) {
      if (value.containsKey(field)) {
        summaryValue.put(field, value.getValue(field));
      }
    }
    var summary = setting.copy().put("value", summaryValue);
    summary.remove("_version");
    return summary;
  }

    private static @NotNull List<String> ignoredProperties() {
    return List.of("metadata");
  }

  public static JsonObject buildIncorrectWiserEmailSettings() {
    return new JsonObject()
      .put("id", CONFIG_ID)
      .put("key", "smtp-configuration")
      .put("value", buildIncorrectWiserSmtpConfiguration())
      .put("scope", "mod-email")
      .put("_version", 1);
  }

  public static JsonObject buildValidEmailSettings() {
    return new JsonObject()
      .put("id", CONFIG_ID)
      .put("key", "smtp-configuration")
      .put("value", buildSmtpConfiguration())
      .put("scope", "mod-email")
      .put("_version", 1);
  }

  private static JsonObject buildEmailSettings(String key, JsonObject value) {
    return buildEmailSettings(key, value, CONFIG_ID);
  }

  private static JsonObject buildEmailSettings(String key, JsonObject value, String id) {
    return new JsonObject()
      .put("id", id)
      .put("key", key)
      .put("value", value)
      .put("scope", "mod-email")
      .put("_version", 1);
  }

  public static JsonObject buildValidEmailSettings(String id, JsonObject value) {
    return new JsonObject()
      .put("id", id)
      .put("key", "smtp-configuration")
      .put("value", value)
      .put("scope", "mod-email")
      .put("_version", 1);
  }
}

