package org.folio.exceptions;

public class EmailConfigurationNotFoundException extends RuntimeException {
  public EmailConfigurationNotFoundException() {
    super("Email configuration not found");
  }
}
