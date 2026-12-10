# Clinic Appointment System – Final (Iteration IV)

This `iteration-4/` folder holds the **final version of every artifact**. Earlier folders (`iteration-1` to `iteration-3`) are previous submissions, kept for history only.

Team: Sonia Singh 40098260, Liyan Al-Mosaria 40251099, Hala Belamri 40221036

**Demo video:** https://drive.google.com/file/d/1-hjSwuDa33UAWvBX9JnT0sa0woxaIevS/view?usp=drive_link

## Final artifacts
- [Use case diagram](docs/use-case-diagram.png)
- [Use cases, SSD index and operation contracts](docs/use-cases-and-contracts.md)
- [System sequence diagrams (UC1 to UC14)](docs/ssd/)
- [Domain model](docs/domain-model.png)
- [OCL constraints](docs/ocl-constraints.md)
- [Class diagram](docs/class-diagram.png), [persistence classes](docs/persistence-class-diagram.png), [calendar export classes](docs/calendar-class-diagram.png)
- [Interaction diagrams](docs/interaction/)
- [System data model](docs/system-data-model.png)

All domain objects are stored in SQLite: professionals, availability slots, patients,
resources, medical services (with their resource requirements), appointments and resource allocations.
The app loads the database when it starts and saves after every operation, so data survives a restart.

## Run
```bash
mvn test                                                 # booking, persistence and calendar export tests
mvn -q compile exec:java                                 # menu, data kept in ./clinic.db
mvn -q compile exec:java -Dexec.args="--db other.db"     # use another database file
mvn -q compile exec:java -Dexec.args=--reset             # delete the file and start again from sample data
mvn -q compile exec:java -Dexec.args=--demo              # scripted walkthrough on an in-memory DB
```
A new (empty) database is filled with the sample data from the spec on first start.
Menu option **6) Database status** shows the row count of every table.
`*.db` files are git-ignored.

## Design (Fowler's data source patterns)
| Pattern | Where |
|---|---|
| **Data Mapper**: domain classes know nothing about SQL | `persistence/*Mapper` (one per class) |
| **Identity Map**: one object per row, so foreign keys resolve to shared objects | `IdentityMap`, used while loading |
| **Foreign Key Mapping** | slot → professional, appointment → patient / slot / service |
| **Association Table Mapping** | `resource_requirement` (MedicalService ↔ Resource + quantity) |
| **Dependent Mapping** | `resource_allocation` rows are owned by their appointment (replaced on save, cascade on delete) |
| **Embedded Value** | `TimeSlot` → `date`, `start_time`, `end_time` columns |
| **Facade** | `ClinicStore.load()` / `save(clinic)`: the only persistence API the app uses |

`save()` writes everything in **one transaction** (all or nothing) and is safe to repeat:
rows are inserted or updated (UPSERT) and never duplicated. Appointments still being booked
(PENDING) are not saved.

The schema enforces several business rules itself (see `docs/system-data-model.png`):
start time before end time, one BOOKED appointment per slot, no two slots of a professional starting
at the same time, valid enum values, foreign keys (`PRAGMA foreign_keys = ON`).

## Files
- `src/main/resources/schema.sql`: the schema (applied automatically; idempotent)
- `src/main/java/clinic/persistence/`: `Database`, `ClinicStore`, the mappers, `IdentityMap`, `DataAccessException`
- domain changes: `restore…` methods for persistence, referral support and calendar export abstractions
- `docs/system-data-model.png`: **System Data Model** (UML)
- `docs/persistence-class-diagram.png`: persistence classes, for the updated class diagram

## Adding a new class (e.g. waiting list, referral)
1. Add its `CREATE TABLE IF NOT EXISTS` to `schema.sql` (FKs to existing tables).
2. Write a `XxxMapper` with `loadAll(c, clinic, …identity maps it needs)` and `save(c, x)` (UPSERT).
3. Call it from `ClinicStore.load()` and `save()`, placed after the tables it references.
4. Update the system data model diagram and add a round-trip test in `PersistenceTest`.

## Calendar Export (iCalendar)

Administrative staff can export booked appointments to an iCalendar (`.ics`) file
using the calendar export option in the main menu.

Appointments can be filtered by:
- Healthcare professional ID
- Patient ID
- Referral type

The start date defaults to the current date when left blank.
Only booked appointments are exported; cancelled appointments are excluded.

Exported events contain appointment times and a generic title without confidential
patient information, such as patient names, RAMQ numbers, insurance information
or diagnoses.

### Design (Gateway Pattern)

The calendar export integration uses iCal4j through the Gateway design pattern,
keeping the domain independent of the external calendar library.

| Class | Responsibility |
|---|---|
| `CalendarEvent` | Represents exportable appointment information |
| `CalendarExportCriteria` | Defines filtering criteria and start date |
| `CalendarGateway` | Defines the calendar export interface |
| `ICal4jGateway` | Generates the iCalendar file using iCal4j |
| `CalendarExportController` | Filters appointments and coordinates calendar export |

### Diagrams

- [Updated Class Diagram](docs/class-diagram.png)
- [Calendar Export Class Diagram](docs/calendar-class-diagram.png)
- [Calendar Export Sequence Diagram](docs/interaction/interaction-uc14-calendar-export.png)

The PlantUML sources (`.puml`) are in `iteration-3/docs/`.

### Testing

Calendar export tests can be executed using:

```bash
mvn test
```
