package org.folio.util;

import static java.util.Collections.emptyList;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.apache.commons.collections4.CollectionUtils;
import org.folio.rest.jaxrs.model.Identity;
import org.folio.rest.jaxrs.model.Parameter;

public class IdentityValidation {

  private IdentityValidation() {
    throw new IllegalStateException("Utility class cannot be initialized");
  }

  /**
   * Collects validation parameters for identities that share the same address.
   *
   * @param identities - configured identities, may be null or empty
   * @return one parameter per duplicated address, in order of first duplicate occurrence
   */
  public static List<Parameter> collectDuplicateIdentityAddresses(List<Identity> identities) {
    if (CollectionUtils.isEmpty(identities)) {
      return emptyList();
    }
    Set<String> seen = new HashSet<>();
    Set<String> duplicates = new LinkedHashSet<>();
    for (Identity identity : identities) {
      String address = identity.getAddress();
      if (address != null && !seen.add(address)) {
        duplicates.add(address);
      }
    }
    return duplicates.stream()
      .map(address -> new Parameter()
        .withKey("value.identities")
        .withValue("duplicate address: " + address))
      .toList();
  }
}
