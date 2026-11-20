package pt.glsmanagement.platform.billing;

import java.util.*;

public interface BillingZoneLookup {
    boolean allActive(Set<UUID> ids);
    Set<UUID> matching(String country, String postalCode);
}
