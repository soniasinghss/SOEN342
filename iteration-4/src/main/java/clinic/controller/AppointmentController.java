package clinic.controller;

import clinic.domain.Appointment;
import clinic.domain.AppointmentBook;
import clinic.domain.AvailabilitySlot;
import clinic.domain.BookingException;
import clinic.domain.Clinic;
import clinic.domain.MedicalService;
import clinic.domain.Patient;
import clinic.domain.ResourceAllocation;
import clinic.domain.ResourcePool;
import clinic.domain.ResourceRequirement;

import java.util.List;
import java.util.Optional;

/**
 * GRASP Controller (use-case handler) for UC1 Book, UC2 Reschedule and UC3 Cancel Appointment.
 * Each public method is one system operation from the SSDs.
 */
public class AppointmentController {
    private final Clinic clinic;

    private Appointment current;           // UC1: booking in progress
    private Appointment rescheduling;      // UC2: appointment being moved
    private AvailabilitySlot newSlot;      // UC2: slot it will move to

    public AppointmentController(Clinic clinic) {
        this.clinic = clinic;
    }

    // ---------------------------------------------------------------- UC1 Book Appointment

    /** SO1: startBooking(channel) - a patient has arrived at the desk (WALK_IN) or calls (PHONE). */
    public Appointment startBooking(Appointment.Channel channel) {
        current = clinic.getAppointments().createAppointment(channel);
        return current;
    }

    /** SO2: identifyPatient(ramqOrPhone) - empty result means the patient must be registered. */
    public Optional<Patient> identifyPatient(String ramqOrPhone) {
        requireBooking();
        Optional<Patient> patient = clinic.getPatients().find(ramqOrPhone);
        patient.ifPresent(current::setPatient);
        return patient;
    }

    /** SO2 (alt): registerPatient(...) - new patient; RAMQ and insurance may be null. */
    public Patient registerPatient(String firstName, String lastName, String telephone,
                                   String ramqNo, String insurance) {
        requireBooking();
        Patient patient = clinic.getPatients().register(firstName, lastName, telephone, ramqNo, insurance);
        current.setPatient(patient);
        return patient;
    }

    // Iteration III: capture the optional referral before confirming a booking.
    public void recordReferral(clinic.domain.Referral referral) {
        requireBooking();
        current.setReferral(referral);
    }

    /** SO4: selectSlot(slotId, serviceName) - returns the resources that will be reserved. */
    public List<ResourceRequirement> selectSlot(int slotId, String serviceName) {
        requireBooking();
        if (current.getPatient() == null) {
            throw new BookingException("Identify the patient before selecting a slot");
        }
        AvailabilitySlot slot = clinic.getSchedule().findSlot(slotId);
        MedicalService service = clinic.findService(serviceName);
        if (!slot.isOpen()) {
            throw new BookingException("Slot #" + slotId + " is no longer available");
        }
        if (clinic.getAppointments().hasConflict(current.getPatient(), slot.getTime(), null)) {
            throw new BookingException(current.getPatient().getFullName()
                    + " already has an appointment at " + slot.getTime());
        }
        if (!clinic.getResources().canSatisfy(service.getRequirements(), slot.getTime())) {
            throw new BookingException("Resources for " + service.getName()
                    + " are not available on " + slot.getTime());
        }
        current.setSlot(slot, service);
        return service.getRequirements();
    }

    /** SO5: confirmBooking() - reserves the resources, books the slot, records the appointment. */
    public Appointment confirmBooking() {
        requireBooking();
        if (current.getSlot() == null) {
            throw new BookingException("Select a slot before confirming");
        }
        List<ResourceAllocation> allocations = clinic.getResources()
                .allocate(current.getService().getRequirements(), current.getTime());
        try {
            current.confirm(allocations);
        } catch (BookingException e) {
            clinic.getResources().release(allocations);
            throw e;
        }
        clinic.getAppointments().add(current);
        Appointment booked = current;
        current = null;
        return booked;
    }

    // ------------------------------------------------- shared by UC2 / UC3

    /** findAppointments(ramqOrPhone) - the patient's booked appointments. */
    public List<Appointment> findAppointments(String ramqOrPhone) {
        Patient patient = clinic.getPatients().find(ramqOrPhone)
                .orElseThrow(() -> new BookingException("No patient matches " + ramqOrPhone));
        return clinic.getAppointments().findBooked(patient);
    }

    // ---------------------------------------------------------------- UC2 Reschedule

    /** SO2: startReschedule(appointmentId). */
    public Appointment startReschedule(int appointmentId) {
        Appointment appt = clinic.getAppointments().find(appointmentId);
        if (!appt.isBooked()) {
            throw new BookingException("Only booked appointments can be rescheduled");
        }
        rescheduling = appt;
        newSlot = null;
        return appt;
    }

    /** SO4: selectNewSlot(slotId) - same service, same patient, new time/professional. */
    public AvailabilitySlot selectNewSlot(int slotId) {
        if (rescheduling == null) throw new BookingException("No reschedule in progress");
        AvailabilitySlot slot = clinic.getSchedule().findSlot(slotId);
        if (!slot.isOpen()) {
            throw new BookingException("Slot #" + slotId + " is no longer available");
        }
        AppointmentBook book = clinic.getAppointments();
        if (book.hasConflict(rescheduling.getPatient(), slot.getTime(), rescheduling)) {
            throw new BookingException("Patient already has an appointment at " + slot.getTime());
        }
        List<ResourceRequirement> reqs = rescheduling.getService().getRequirements();
        if (!clinic.getResources().canSatisfy(reqs, slot.getTime(), rescheduling.getAllocations())) {
            throw new BookingException("Resources are not available on " + slot.getTime());
        }
        newSlot = slot;
        return slot;
    }

    /** SO5: confirmReschedule() - moves resources and slot; the old slot becomes open again. */
    public Appointment confirmReschedule() {
        if (rescheduling == null || newSlot == null) {
            throw new BookingException("Select a new slot before confirming");
        }
        ResourcePool pool = clinic.getResources();
        List<ResourceRequirement> reqs = rescheduling.getService().getRequirements();
        List<ResourceAllocation> old = rescheduling.getAllocations();
        // re-check: something may have changed since selectNewSlot; nothing is modified on failure
        if (!newSlot.isOpen() || !pool.canSatisfy(reqs, newSlot.getTime(), old)) {
            throw new BookingException("Slot #" + newSlot.getId() + " or its resources were taken meanwhile");
        }
        pool.release(old);
        List<ResourceAllocation> fresh = pool.allocate(reqs, newSlot.getTime());
        rescheduling.reschedule(newSlot, fresh);
        Appointment moved = rescheduling;
        rescheduling = null;
        newSlot = null;
        return moved;
    }

    // ---------------------------------------------------------------- UC3 Cancel

    /**
     * SO2: cancelAppointment(appointmentId) - releases resources and the slot.
     * Returns the freed slot (Iteration III: offered to the waiting list).
     */
    public AvailabilitySlot cancelAppointment(int appointmentId) {
        Appointment appt = clinic.getAppointments().find(appointmentId);
        if (!appt.isBooked()) {
            throw new BookingException("Appointment #" + appointmentId + " is not booked");
        }
        clinic.getResources().release(appt.getAllocations());
        AvailabilitySlot freed = appt.getSlot();
        appt.cancel();
        return freed;
    }

    private void requireBooking() {
        if (current == null) throw new BookingException("Call startBooking first");
    }
}
