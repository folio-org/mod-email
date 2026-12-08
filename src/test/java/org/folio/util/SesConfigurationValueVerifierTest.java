package org.folio.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import io.vertx.core.json.JsonObject;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.folio.exceptions.EmailSettingsException;
import org.junit.Test;

public class SesConfigurationValueVerifierTest {

  @Test
  public void verify_positive_emptyObject() {
    try {
      SesConfigurationValueVerifier.verify(new LinkedHashMap<String, Object>());
    } catch (EmailSettingsException e) {
      fail("Expected no EmailSettingsException for an empty object, but got: " + e.getMessage());
    }
  }

  @Test
  public void verify_positive_regionSet() {
    var value = new LinkedHashMap<String, Object>();
    value.put("region", "eu-central-1");

    try {
      SesConfigurationValueVerifier.verify(value);
    } catch (EmailSettingsException e) {
      fail("Expected no EmailSettingsException for a valid region, but got: " + e.getMessage());
    }
  }

  @Test
  public void verify_positive_readmeExample() {
    var json = """
      {
        "region": "eu-central-1",
        "configurationSetName": "folio-email",
        "from": "noreply@folio.org",
        "expirationHours": 24,
        "identities": [
          {
            "address": "noreply@folio.org",
            "name": "FOLIO Notifications"
          },
          {
            "address": "circulation@folio.org",
            "name": "Library Circulation"
          }
        ],
        "emailHeaders": [
          {
            "name": "Reply-To",
            "value": "noreply@folio.org"
          }
        ]
      }
      """;
    var value = new JsonObject(json).getMap();

    try {
      SesConfigurationValueVerifier.verify(value);
    } catch (EmailSettingsException e) {
      fail("Expected the README example to be valid, but got: " + e.getMessage());
    }
  }

  @Test
  public void verify_negative_blankRegion() {
    var value = new LinkedHashMap<String, Object>();
    value.put("region", "  ");

    var exception = assertThrows(EmailSettingsException.class, () ->
      SesConfigurationValueVerifier.verify(value));

    assertEquals("Invalid value in setting", exception.getMessage());
    var parameter = exception.getError().getParameters().getFirst();
    assertEquals("value.region", parameter.getKey());
  }

  @Test
  public void verify_negative_nonStringRegion() {
    var value = new LinkedHashMap<String, Object>();
    value.put("region", 42);

    var exception = assertThrows(EmailSettingsException.class, () ->
      SesConfigurationValueVerifier.verify(value));

    assertEquals("Invalid value in setting", exception.getMessage());
    var parameter = exception.getError().getParameters().getFirst();
    assertEquals("value.region", parameter.getKey());
  }

  @Test
  public void verify_negative_unknownProperty() {
    var value = new LinkedHashMap<String, Object>();
    value.put("unknown", "x");

    var exception = assertThrows(EmailSettingsException.class, () ->
      SesConfigurationValueVerifier.verify(value));

    assertTrue(exception.getMessage().startsWith("Unrecognized field \"unknown\""));
    assertTrue(exception.getError().getParameters().isEmpty());
  }

  @Test
  public void verify_negative_duplicateIdentity() {
    var value = new LinkedHashMap<String, Object>();
    value.put("identities", List.of(
      Map.of("address", "a@b.c", "name", "First"),
      Map.of("address", "a@b.c", "name", "Second")));

    var exception = assertThrows(EmailSettingsException.class, () ->
      SesConfigurationValueVerifier.verify(value));

    assertEquals("Invalid value in setting", exception.getMessage());
    var parameter = exception.getError().getParameters().getFirst();
    assertEquals("value.identities", parameter.getKey());
    assertEquals("duplicate address: a@b.c", parameter.getValue());
  }

  @Test
  public void verify_negative_notAnObject() {
    var exception = assertThrows(EmailSettingsException.class, () ->
      SesConfigurationValueVerifier.verify("test"));

    assertEquals("Invalid value in setting", exception.getMessage());
    var parameter = exception.getError().getParameters().getFirst();
    assertEquals("value", parameter.getKey());
    assertEquals("must be an object", parameter.getValue());
  }

  @Test
  public void constructor_isPrivateAndThrows() throws Exception {
    var ctor = SesConfigurationValueVerifier.class.getDeclaredConstructor();
    assertTrue(Modifier.isPrivate(ctor.getModifiers()));

    ctor.setAccessible(true);

    var exception = assertThrows(InvocationTargetException.class, ctor::newInstance);
    assertTrue(exception.getCause() instanceof IllegalStateException);
    assertEquals("Utility class cannot be initialized", exception.getCause().getMessage());
  }
}
