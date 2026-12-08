package org.folio.domain;

import java.util.List;

import org.folio.rest.jaxrs.model.EmailHeader;
import org.folio.rest.jaxrs.model.Identity;

/**
 * Settings shared by all delivery channel configurations (SMTP, SES).
 */
public interface EmailConfiguration {

  String getFrom();

  List<Identity> getIdentities();

  List<EmailHeader> getEmailHeaders();

  Integer getExpirationHours();
}
