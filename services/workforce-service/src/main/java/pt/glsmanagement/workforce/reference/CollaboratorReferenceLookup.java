package pt.glsmanagement.workforce.reference;

import org.springframework.stereotype.Component;

@Component
public class CollaboratorReferenceLookup {
    private final AccountProfileRepository profiles;
    private final ProfessionalCategoryRepository categories;
    public CollaboratorReferenceLookup(AccountProfileRepository profiles, ProfessionalCategoryRepository categories) {
        this.profiles=profiles; this.categories=categories;
    }
    public boolean activeProfile(String id) { return !"CUSTOMER".equals(id) && profiles.findById(id).map(AccountProfile::active).orElse(false); }
    public boolean activeCategory(String id) { return categories.findById(id).map(ProfessionalCategory::active).orElse(false); }
}
