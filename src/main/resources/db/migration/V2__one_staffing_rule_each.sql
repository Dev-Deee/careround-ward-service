-- One rule per scope, ward, role and shift. Hibernate never made this index; where it was added by hand, this changes nothing.
-- If it fails on duplicates, remove those first: which rule is right is not for a migration to decide.
CREATE UNIQUE INDEX IF NOT EXISTS ux_staffing_requirements_rule
    ON staffing_requirements (scope, ward_id, role, shift_definition_id) NULLS NOT DISTINCT;
