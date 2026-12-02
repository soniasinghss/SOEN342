package clinic.domain;

/** Referral details stay in the clinic, never in the exported calendar. */
public record Referral(String type, String referringProfessional,
                       String requestedSpecialty, String requestedProfessional) {
    public Referral {
        if (type == null || type.isBlank() || referringProfessional == null || referringProfessional.isBlank())
            throw new IllegalArgumentException("Referral type and referring professional are required");
        if ((requestedSpecialty == null || requestedSpecialty.isBlank()) &&
            (requestedProfessional == null || requestedProfessional.isBlank()))
            throw new IllegalArgumentException("Specify a requested specialty or professional");
        type = type.trim();
    }
}
