package org.folio.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import org.folio.exceptions.EmailSettingsException;
import org.junit.Test;

public class DeliveryChannelValueVerifierTest {

  @Test
  public void verify_positive_smtp() {
    try {
      DeliveryChannelValueVerifier.verify(channelValue("SMTP"));
    } catch (EmailSettingsException e) {
      fail("Expected no EmailSettingsException for SMTP, but got: " + e.getMessage());
    }
  }

  @Test
  public void verify_positive_ses() {
    try {
      DeliveryChannelValueVerifier.verify(channelValue("SES"));
    } catch (EmailSettingsException e) {
      fail("Expected no EmailSettingsException for SES, but got: " + e.getMessage());
    }
  }

  @Test
  public void verify_negative_unknownChannel() {
    var value = channelValue("X");

    var exception = assertThrows(EmailSettingsException.class, () ->
      DeliveryChannelValueVerifier.verify(value));

    assertTrue(exception.getMessage().contains("X"));
    assertTrue(exception.getError().getParameters().isEmpty());
  }

  @Test
  public void verify_negative_lowercaseChannel() {
    var value = channelValue("ses");

    assertThrows(EmailSettingsException.class, () -> DeliveryChannelValueVerifier.verify(value));
  }

  @Test
  public void verify_negative_unknownProperty() {
    var value = channelValue("SES");
    value.put("extra", "x");

    assertThrows(EmailSettingsException.class, () -> DeliveryChannelValueVerifier.verify(value));
  }

  @Test
  public void verify_negative_missingChannel() {
    var exception = assertThrows(EmailSettingsException.class, () ->
      DeliveryChannelValueVerifier.verify(new LinkedHashMap<String, Object>()));

    assertEquals("Invalid value in setting", exception.getMessage());
    var parameter = exception.getError().getParameters().getFirst();
    assertEquals("value.channel", parameter.getKey());
    assertEquals("must not be null", parameter.getValue());
  }

  @Test
  public void verify_negative_notAnObject() {
    var exception = assertThrows(EmailSettingsException.class, () ->
      DeliveryChannelValueVerifier.verify("SES"));

    assertEquals("Invalid value in setting", exception.getMessage());
    var parameter = exception.getError().getParameters().getFirst();
    assertEquals("value", parameter.getKey());
    assertEquals("must be an object", parameter.getValue());
  }

  @Test
  public void constructor_isPrivateAndThrows() throws Exception {
    var ctor = DeliveryChannelValueVerifier.class.getDeclaredConstructor();
    assertTrue(Modifier.isPrivate(ctor.getModifiers()));

    ctor.setAccessible(true);

    var exception = assertThrows(InvocationTargetException.class, ctor::newInstance);
    assertTrue(exception.getCause() instanceof IllegalStateException);
    assertEquals("Utility class cannot be initialized", exception.getCause().getMessage());
  }

  private static LinkedHashMap<String, Object> channelValue(String channel) {
    var value = new LinkedHashMap<String, Object>();
    value.put("channel", channel);
    return value;
  }
}
