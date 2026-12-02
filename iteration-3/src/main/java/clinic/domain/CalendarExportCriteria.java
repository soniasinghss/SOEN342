package clinic.domain;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

public record CalendarExportCriteria(FilterType type, String value, LocalDate startDate) {
    public enum FilterType { PROFESSIONAL, PATIENT, REFERRAL_TYPE }
    public CalendarExportCriteria {
        Objects.requireNonNull(type);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Filter value required");
        value = value.trim();
        if (startDate == null) startDate = LocalDate.now(ZoneId.of("America/Toronto"));
    }
}
