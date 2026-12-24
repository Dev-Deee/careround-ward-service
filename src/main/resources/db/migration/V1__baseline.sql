-- The schema as Hibernate built it before Flyway. Databases from that time are taken over as version 1 without running this.

CREATE TABLE public.attendance (
    id uuid NOT NULL,
    clock_in_at timestamp(6) with time zone NOT NULL,
    clock_out_at timestamp(6) with time zone,
    staff_id uuid NOT NULL,
    staff_role character varying(255) NOT NULL,
    status character varying(255) NOT NULL,
    ward_id uuid NOT NULL,
    shift_definition_id uuid NOT NULL,
    CONSTRAINT attendance_staff_role_check CHECK (staff_role IN ('NURSE', 'DOCTOR')),
    CONSTRAINT attendance_status_check CHECK (status IN ('CLOCKED_IN', 'CLOCKED_OUT'))
);

CREATE TABLE public.audit_log_entries (
    id uuid NOT NULL,
    action character varying(255) NOT NULL,
    actor_id uuid NOT NULL,
    actor_role character varying(255) NOT NULL,
    entry_hash character varying(255) NOT NULL,
    previous_hash character varying(255),
    reason text,
    resource_id uuid NOT NULL,
    resource_type character varying(255) NOT NULL,
    "timestamp" timestamp(6) with time zone NOT NULL,
    ward_context uuid
);

CREATE TABLE public.charge_assignments (
    id uuid NOT NULL,
    expires_at timestamp(6) with time zone,
    granted_at timestamp(6) with time zone NOT NULL,
    granted_by uuid NOT NULL,
    nurse_id uuid NOT NULL,
    status character varying(255) NOT NULL,
    ward_id uuid NOT NULL,
    shift_definition_id uuid NOT NULL,
    CONSTRAINT charge_assignments_status_check CHECK (status IN ('ACTIVE', 'TRANSFERRED', 'EXPIRED'))
);

CREATE TABLE public.charge_succession_windows (
    id uuid NOT NULL,
    claim_deadline timestamp(6) with time zone NOT NULL,
    claimed_by_nurse_id uuid,
    opened_at timestamp(6) with time zone NOT NULL,
    status character varying(255) NOT NULL,
    vacated_nurse_id uuid NOT NULL,
    ward_id uuid NOT NULL,
    shift_definition_id uuid NOT NULL,
    CONSTRAINT charge_succession_windows_status_check CHECK (status IN ('OPEN', 'CLAIMED', 'AUTO_ASSIGNED'))
);

CREATE TABLE public.handover_notes (
    id uuid NOT NULL,
    handover_id uuid NOT NULL,
    note text NOT NULL,
    patient_id uuid NOT NULL,
    urgency character varying(255) NOT NULL,
    CONSTRAINT handover_notes_urgency_check CHECK (urgency IN ('ROUTINE', 'WATCH', 'URGENT'))
);

CREATE TABLE public.handovers (
    id uuid NOT NULL,
    incoming_charge_nurse_id uuid NOT NULL,
    initiated_at timestamp(6) with time zone NOT NULL,
    outgoing_charge_nurse_id uuid NOT NULL,
    public_id uuid NOT NULL,
    signed_off_at timestamp(6) with time zone,
    status character varying(255) NOT NULL,
    ward_id uuid NOT NULL,
    incoming_shift_id uuid NOT NULL,
    outgoing_shift_id uuid NOT NULL,
    CONSTRAINT handovers_status_check CHECK (status IN ('PENDING', 'HANDED_OVER'))
);

CREATE TABLE public.shift_definitions (
    id uuid NOT NULL,
    end_time time(0) without time zone NOT NULL,
    name character varying(255) NOT NULL,
    start_time time(0) without time zone NOT NULL
);

CREATE TABLE public.staffing_requirements (
    id uuid NOT NULL,
    floor integer NOT NULL,
    ratio integer NOT NULL,
    role character varying(255) NOT NULL,
    scope character varying(255) NOT NULL,
    ward_id uuid,
    shift_definition_id uuid NOT NULL,
    CONSTRAINT staffing_requirements_role_check CHECK (role IN ('NURSE', 'DOCTOR')),
    CONSTRAINT staffing_requirements_scope_check CHECK (scope IN ('HOSPITAL_DEFAULT', 'WARD_OVERRIDE', 'WARD'))
);

CREATE TABLE public.wards (
    id uuid NOT NULL,
    capacity integer NOT NULL,
    name character varying(255) NOT NULL,
    public_id uuid NOT NULL
);

ALTER TABLE ONLY public.attendance
    ADD CONSTRAINT attendance_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.audit_log_entries
    ADD CONSTRAINT audit_log_entries_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.charge_assignments
    ADD CONSTRAINT charge_assignments_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.charge_succession_windows
    ADD CONSTRAINT charge_succession_windows_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.handover_notes
    ADD CONSTRAINT handover_notes_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.handovers
    ADD CONSTRAINT handovers_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.shift_definitions
    ADD CONSTRAINT shift_definitions_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.staffing_requirements
    ADD CONSTRAINT staffing_requirements_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.handovers
    ADD CONSTRAINT uk9rri2u2mfi9ybhf4234ah28sy UNIQUE (public_id);

ALTER TABLE ONLY public.shift_definitions
    ADD CONSTRAINT ukbrtv3cyrmf3i0d58hs824klpp UNIQUE (name);

ALTER TABLE ONLY public.wards
    ADD CONSTRAINT ukc5lfrvifrb65hl0574x5tf8vt UNIQUE (public_id);

ALTER TABLE ONLY public.wards
    ADD CONSTRAINT ukp4qpc4vqg3wmcws774tb1v0qo UNIQUE (name);

ALTER TABLE ONLY public.audit_log_entries
    ADD CONSTRAINT uksr2ii6vp34rw8uycp63yh9q2j UNIQUE (entry_hash);

ALTER TABLE ONLY public.wards
    ADD CONSTRAINT wards_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.staffing_requirements
    ADD CONSTRAINT fk5v6dm9gv4k9fcv6lownwqg1cv FOREIGN KEY (shift_definition_id) REFERENCES public.shift_definitions(id);

ALTER TABLE ONLY public.attendance
    ADD CONSTRAINT fk8ww1en4qulhp0hyvywjl6x7dq FOREIGN KEY (shift_definition_id) REFERENCES public.shift_definitions(id);

ALTER TABLE ONLY public.charge_assignments
    ADD CONSTRAINT fkcdw878lfh41ia7wn8vplq0co2 FOREIGN KEY (shift_definition_id) REFERENCES public.shift_definitions(id);

ALTER TABLE ONLY public.handovers
    ADD CONSTRAINT fkifwldgmn8l09klqlyo7kh0e9o FOREIGN KEY (outgoing_shift_id) REFERENCES public.shift_definitions(id);

ALTER TABLE ONLY public.charge_succession_windows
    ADD CONSTRAINT fkpiowquw7c8midq9hhuchl4m64 FOREIGN KEY (shift_definition_id) REFERENCES public.shift_definitions(id);

ALTER TABLE ONLY public.handovers
    ADD CONSTRAINT fktaxrac4iartujis954x2qepqv FOREIGN KEY (incoming_shift_id) REFERENCES public.shift_definitions(id);

