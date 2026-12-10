# OCL Constraints - Iteration III

These constraints refer to the classes in the updated class diagram, [class-diagram.png](class-diagram.png). Navigation follows the association ends in that diagram: `Appointment.slot`, `Appointment.allocations`, `Appointment.referral`, `AvailabilitySlot.professional`, `AvailabilitySlot.time`, `ResourceAllocation.resource`, `ResourceAllocation.time`.

An appointment's time is the time of its slot (`Appointment.getTime() = slot.time`).

## Helper operation

Two time slots overlap only if they share a date and their intervals intersect with a strict inequality. So 09:00-09:30 and 09:30-10:00 do not overlap, as the spec requires.

```
context TimeSlot::overlaps(other : TimeSlot) : Boolean
body: self.date = other.date
      and self.start < other.end
      and other.start < self.end
```

| a | b | a.start < b.end | b.start < a.end | overlap? |
|---|---|---|---|---|
| 09:00-09:30 | 09:30-10:00 | 09:00 < 10:00 true | 09:30 < 09:30 false | no |
| 09:00-09:45 | 09:30-10:00 | 09:00 < 10:00 true | 09:30 < 09:45 true | yes |

## C1 - Every appointment must have a start time earlier than its end time

```
context Appointment
inv StartBeforeEnd:
    self.slot->notEmpty() implies self.slot.time.start < self.slot.time.end
```

The same rule holds for every TimeSlot value:

```
context TimeSlot
inv ValidInterval:
    self.start < self.end
```

Enforced in the code by the `TimeSlot` constructor (end must be after start) and in the database by `CHECK (start_time < end_time)`.

## C2 - Every referral must identify a referring professional

```
context Referral
inv HasReferringProfessional:
    not self.referringProfessional.oclIsUndefined()
    and self.referringProfessional.size() > 0
```

## C3 - Every referral must identify a requested specialty or professional

```
context Referral
inv HasRequestedSpecialtyOrProfessional:
    (not self.requestedSpecialty.oclIsUndefined()
        and self.requestedSpecialty.size() > 0)
    or
    (not self.requestedProfessional.oclIsUndefined()
        and self.requestedProfessional.size() > 0)
```

C2 and C3 are checked in the `Referral` record's constructor and by the `CHECK` constraints of the `appointment_referral` table.

## C4 - A booked appointment must be within the availability period of the professional's schedule

```
context Appointment
inv WithinProfessionalAvailability:
    self.status = ApptStatus::BOOKED implies
        self.slot.status = SlotStatus::BOOKED
        and AvailabilitySlot.allInstances()->exists(s |
                s.professional = self.slot.professional
            and s.time.date = self.slot.time.date
            and s.time.start <= self.slot.time.start
            and self.slot.time.end <= s.time.end)
```

In our design an appointment is always booked into an `AvailabilitySlot` of the professional, so the slot itself satisfies the `exists`. `Appointment.confirm()` calls `slot.book()`, which keeps the two statuses in step.

## C5 - A professional may not be double booked

No two distinct booked appointments of the same professional may overlap.

```
context Professional
inv NoDoubleBooking:
    let booked : Set(Appointment) =
        Appointment.allInstances()->select(a |
            a.status = ApptStatus::BOOKED and a.slot.professional = self)
    in
    booked->forAll(a1, a2 |
        a1 <> a2 implies not a1.slot.time.overlaps(a2.slot.time))
```

Enforced by `Schedule.addSlot()` (no overlapping slots for one professional), `AvailabilitySlot.book()` (a slot is booked at most once), and the database's partial unique index on `appointment(slot_id) WHERE status = 'BOOKED'`.

## C6 - No resources may be double booked

At any moment, the units of a resource held by booked appointments may not exceed its capacity. A room or a piece of equipment has capacity 1, so two of its allocations can never overlap. A role, such as a nurse, has capacity equal to the number of people on shift.

```
context Resource
inv NoDoubleBooking:
    let active : Bag(ResourceAllocation) =
        Appointment.allInstances()
            ->select(a | a.status = ApptStatus::BOOKED)
            .allocations
            ->select(ra | ra.resource = self)
    in
    active->forAll(ra |
        active->select(o | o.time.overlaps(ra.time))
              ->collect(quantity)->sum() <= self.capacity)
```

For single-unit resources (capacity = 1) this reduces to:

```
context Resource
inv NoOverlapForSingleUnit:
    self.capacity = 1 implies
        Appointment.allInstances()
            ->select(a | a.status = ApptStatus::BOOKED).allocations
            ->select(ra | ra.resource = self)
            ->forAll(r1, r2 | r1 <> r2 implies not r1.time.overlaps(r2.time))
```

Enforced by `ResourcePool.canSatisfy()` / `allocate()` (`freeUnits(resource, time) >= quantity`), which `AppointmentController.selectSlot()`, `confirmBooking()`, `selectNewSlot()` and `confirmReschedule()` call.
