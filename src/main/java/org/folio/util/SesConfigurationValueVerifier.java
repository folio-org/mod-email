package org.folio.util;

import static io.netty.handler.codec.http.HttpResponseStatus.UNPROCESSABLE_ENTITY;
import static java.util.Collections.emptyList;

import io.vertx.core.json.JsonObject;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.apache.commons.lang3.StringUtils;
import org.folio.exceptions.EmailSettingsException;
import org.folio.rest.jaxrs.model.Error;
import org.folio.rest.jaxrs.model.Parameter;
import org.folio.rest.jaxrs.model.SesConfiguration;

public class SesConfigurationValueVerifier {

  private static final String REGION = "region";

  private SesConfigurationValueVerifier() {
    throw new IllegalStateException("Utility class cannot be initialized");
  }

  /**
   * Verifies the provided value to ensure it is a valid SES configuration.
   *
   * @param value - the value to verify, expected to be a Map
   * @throws EmailSettingsException if the value is invalid or fails validation
   */
  public static void verify(Object value) {
    if (!(value instanceof Map<?, ?> rawValue)) {
      var invalidValueParam = new Parameter().withKey("value").withValue("must be an object");
      throw new EmailSettingsException(
        getValidationError(List.of(invalidValueParam)), UNPROCESSABLE_ENTITY.code());
    }

    try (var validator = Validation.buildDefaultValidatorFactory()) {
      var sesConfiguration = JsonObject.mapFrom(value).mapTo(SesConfiguration.class);
      var parameters = new ArrayList<Parameter>(
        collectViolationsAsParameters(validator.getValidator().validate(sesConfiguration)));
      parameters.addAll(collectInvalidRegion(rawValue));
      parameters.addAll(IdentityValidation.collectDuplicateIdentityAddresses(
        sesConfiguration.getIdentities()));
      if (!parameters.isEmpty()) {
        throw new EmailSettingsException(getValidationError(parameters), UNPROCESSABLE_ENTITY.code());
      }
    } catch (IllegalArgumentException exception) {
      var error = getValidationError(exception.getMessage(), emptyList());
      throw new EmailSettingsException(error, UNPROCESSABLE_ENTITY.code(), exception);
    }
  }

  private static List<Parameter> collectInvalidRegion(Map<?, ?> rawValue) {
    if (!rawValue.containsKey(REGION)) {
      return emptyList();
    }
    var region = rawValue.get(REGION);
    if (region instanceof String regionString && StringUtils.isNotBlank(regionString)) {
      return emptyList();
    }
    return List.of(new Parameter().withKey("value.region").withValue("must be a non-blank string"));
  }

  private static Error getValidationError(List<Parameter> errors) {
    return getValidationError("Invalid value in setting", errors);
  }

  private static Error getValidationError(String message, List<Parameter> errors) {
    return new Error()
      .withCode("validation_error")
      .withMessage(message)
      .withParameters(errors);
  }

  private static List<Parameter> collectViolationsAsParameters(
    Collection<ConstraintViolation<SesConfiguration>> violations) {
    return violations.stream()
      .map(violation -> new Parameter()
        .withKey("value." + violation.getPropertyPath().toString())
        .withValue(violation.getMessage()))
      .toList();
  }
}
