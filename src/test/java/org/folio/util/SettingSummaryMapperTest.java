package org.folio.util;

import static org.folio.util.StubUtils.buildSmtpConfiguration;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import io.vertx.core.json.JsonObject;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.folio.rest.jaxrs.model.EmailHeader;
import org.folio.rest.jaxrs.model.Identity;
import org.folio.rest.jaxrs.model.Metadata;
import org.folio.rest.jaxrs.model.Setting;
import org.folio.rest.jaxrs.model.SettingSummary;
import org.folio.rest.jaxrs.model.SmtpConfiguration;
import org.folio.rest.jaxrs.model.SmtpConfigurationSummary;
import org.junit.Test;

public class SettingSummaryMapperTest {

  @Test
  public void toSettingSummary_smtpConfiguration_keepsOnlySenderSide() {
    var value = buildSmtpConfiguration()
      .put("expirationHours", 12)
      .put("idleTimeout", 30)
      .put("connectTimeout", 10)
      .put("identities", List.of(new JsonObject()
        .put("address", "noreply@folio.org")
        .put("name", "Library")));
    var metadata = new Metadata().withCreatedDate(new Date());
    var setting = new Setting()
      .withId(UUID.randomUUID().toString())
      .withScope(Setting.Scope.MOD_EMAIL)
      .withKey("smtp-configuration")
      .withValue(value.getMap())
      .withVersion(3)
      .withMetadata(metadata);

    var summary = SettingSummaryMapper.toSettingSummary(setting);

    assertEquals(setting.getId(), summary.getId());
    assertEquals(SettingSummary.Scope.MOD_EMAIL, summary.getScope());
    assertEquals("smtp-configuration", summary.getKey());
    assertEquals(metadata, summary.getMetadata());
    assertFalse(JsonObject.mapFrom(summary).containsKey("_version"));

    var expectedValue = new JsonObject()
      .put("from", "noreply@folio.org")
      .put("identities", value.getJsonArray("identities"))
      .put("emailHeaders", value.getJsonArray("emailHeaders"));
    assertEquals(expectedValue, JsonObject.mapFrom(summary.getValue()));
  }

  @Test
  public void toSettingSummary_absentListsStayAbsent() {
    var value = buildSmtpConfiguration();
    value.remove("identities");
    value.remove("emailHeaders");
    var setting = new Setting()
      .withId(UUID.randomUUID().toString())
      .withScope(Setting.Scope.MOD_EMAIL)
      .withKey("smtp-configuration")
      .withValue(value.getMap());

    var summaryValue = JsonObject.mapFrom(SettingSummaryMapper.toSettingSummary(setting).getValue());

    // like the item GET, which returns the stored value as it is
    assertEquals(new JsonObject().put("from", "noreply@folio.org"), summaryValue);
  }

  @Test
  public void toSettingSummary_emptyListsStayEmpty() {
    var value = buildSmtpConfiguration()
      .put("identities", List.of())
      .put("emailHeaders", List.of());
    var setting = new Setting()
      .withId(UUID.randomUUID().toString())
      .withScope(Setting.Scope.MOD_EMAIL)
      .withKey("smtp-configuration")
      .withValue(value.getMap());

    var summaryValue = JsonObject.mapFrom(SettingSummaryMapper.toSettingSummary(setting).getValue());

    assertEquals(new JsonObject()
      .put("from", "noreply@folio.org")
      .put("identities", List.of())
      .put("emailHeaders", List.of()), summaryValue);
  }

  @Test
  public void toSettingSummary_unknownKey_hasNoValue() {
    var setting = new Setting()
      .withId(UUID.randomUUID().toString())
      .withScope(Setting.Scope.MOD_EMAIL)
      .withKey("some-other-key")
      .withValue(new JsonObject().put("password", "secret").getMap());

    var summary = SettingSummaryMapper.toSettingSummary(setting);

    assertEquals("some-other-key", summary.getKey());
    assertNull(summary.getValue());
  }

  @Test
  public void toSettingSummary_valueCannotBeConverted_hasNoValue() {
    var setting = new Setting()
      .withId(UUID.randomUUID().toString())
      .withScope(Setting.Scope.MOD_EMAIL)
      .withKey("smtp-configuration")
      .withValue(new JsonObject().put("port", "not a number").put("password", "secret").getMap());

    var summary = SettingSummaryMapper.toSettingSummary(setting);

    assertEquals(setting.getId(), summary.getId());
    assertNull(summary.getValue());
  }

  @Test
  public void toSettingSummary_valueIsNotAnObject_hasNoValue() {
    var setting = new Setting()
      .withId(UUID.randomUUID().toString())
      .withScope(Setting.Scope.MOD_EMAIL)
      .withKey("smtp-configuration")
      .withValue("plain string");

    assertNull(SettingSummaryMapper.toSettingSummary(setting).getValue());
  }

  @Test
  public void toSmtpConfigurationSummary_copiesAllowlistedFieldsOnly() {
    var identities = List.of(new Identity().withAddress("a@folio.org").withName("A"));
    var headers = List.of(new EmailHeader().withName("Reply-To").withValue("r@folio.org"));
    var configuration = new SmtpConfiguration()
      .withId(UUID.randomUUID().toString())
      .withHost("smtp.example.org")
      .withPort(587)
      .withUsername("user")
      .withPassword("secret")
      .withFrom("noreply@folio.org")
      .withIdentities(identities)
      .withEmailHeaders(headers);

    var expected = new SmtpConfigurationSummary()
      .withId(configuration.getId())
      .withFrom("noreply@folio.org")
      .withIdentities(identities)
      .withEmailHeaders(headers);

    assertEquals(expected, SettingSummaryMapper.toSmtpConfigurationSummary(configuration));
  }

  @Test
  public void toSmtpConfigurationSummary_nullLists() {
    var configuration = new SmtpConfiguration()
      .withHost("smtp.example.org")
      .withIdentities(null)
      .withEmailHeaders(null);

    var summary = SettingSummaryMapper.toSmtpConfigurationSummary(configuration);

    assertNull(summary.getIdentities());
    assertNull(summary.getEmailHeaders());
    assertNull(summary.getFrom());
  }
}
