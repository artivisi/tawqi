-- ANY_ORDER: every signer is asked on submission and signs in any order (issue #2).
ALTER TABLE signing_workflows DROP CONSTRAINT chk_workflow_type;
ALTER TABLE signing_workflows ADD CONSTRAINT chk_workflow_type
    CHECK (workflow_type IN ('SINGLE', 'SEQUENTIAL', 'ANY_ORDER'));
