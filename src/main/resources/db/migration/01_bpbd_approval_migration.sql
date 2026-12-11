-- ============================================================
-- BPBD APPROVAL MIGRATION
-- Baseline rule: all rows already present at first application
-- are marked Disetujui. Every subsequent INSERT defaults Menunggu.
-- This script is safe to rerun: the baseline update runs once only.
-- Take a database backup before running.
-- ============================================================

BEGIN;

-- Migration marker prevents a later rerun from converting newly
-- submitted Menunggu records into Disetujui.
CREATE TABLE IF NOT EXISTS bidang2.bpbd_data_migration_log (
    migration_key VARCHAR(120) PRIMARY KEY,
    applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 1. Add status columns if they do not exist yet.
ALTER TABLE bidang2.kejadian_bencana
    ADD COLUMN IF NOT EXISTS status_approval VARCHAR(20);
ALTER TABLE bidang2.logistik_masuk
    ADD COLUMN IF NOT EXISTS status_approval VARCHAR(20);
ALTER TABLE bidang2.logistik_keluar
    ADD COLUMN IF NOT EXISTS status_approval VARCHAR(20);

-- 2. One-time baseline: mark all current rows Disetujui.
--    If this migration is rerun later, newly created Menunggu rows
--    will remain Menunggu because the marker already exists.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM bidang2.bpbd_data_migration_log
        WHERE migration_key = 'approval_baseline_20261210'
    ) THEN
        UPDATE bidang2.kejadian_bencana SET status_approval = 'Disetujui';
        UPDATE bidang2.logistik_masuk SET status_approval = 'Disetujui';
        UPDATE bidang2.logistik_keluar SET status_approval = 'Disetujui';

        INSERT INTO bidang2.bpbd_data_migration_log (migration_key)
        VALUES ('approval_baseline_20261210');
    END IF;
END $$;

-- 3. New records are pending until a validator approves them.
ALTER TABLE bidang2.kejadian_bencana
    ALTER COLUMN status_approval SET DEFAULT 'Menunggu',
    ALTER COLUMN status_approval SET NOT NULL;
ALTER TABLE bidang2.logistik_masuk
    ALTER COLUMN status_approval SET DEFAULT 'Menunggu',
    ALTER COLUMN status_approval SET NOT NULL;
ALTER TABLE bidang2.logistik_keluar
    ALTER COLUMN status_approval SET DEFAULT 'Menunggu',
    ALTER COLUMN status_approval SET NOT NULL;

-- 4. Audit snapshots preserve the record before optional hard deletion.
CREATE TABLE IF NOT EXISTS bidang2.validasi_audit (
    id_audit BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    jenis_data VARCHAR(40) NOT NULL,
    id_record TEXT NOT NULL,
    aksi VARCHAR(40) NOT NULL,
    status_baru VARCHAR(20),
    alasan TEXT,
    snapshot_data JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_validasi_audit_created
    ON bidang2.validasi_audit (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_validasi_audit_record
    ON bidang2.validasi_audit (jenis_data, id_record);

-- 5. Dashboard kebencanaan must query this approved-only view.
CREATE OR REPLACE VIEW bidang2.v_kejadian_bencana_disetujui AS
SELECT *
FROM bidang2.kejadian_bencana
WHERE status_approval = 'Disetujui';

-- 6. Indexes for validation queues and status-filtered operations.
CREATE INDEX IF NOT EXISTS idx_kejadian_bencana_approval_date
    ON bidang2.kejadian_bencana (status_approval, tanggal_lapor DESC);
CREATE INDEX IF NOT EXISTS idx_logistik_masuk_approval_date
    ON bidang2.logistik_masuk (status_approval, tanggal DESC);
CREATE INDEX IF NOT EXISTS idx_logistik_keluar_approval_date
    ON bidang2.logistik_keluar (status_approval, tanggal_transaksi DESC);

COMMIT;

-- Verification queries:
-- SELECT status_approval, COUNT(*) FROM bidang2.kejadian_bencana GROUP BY status_approval;
-- SELECT status_approval, COUNT(*) FROM bidang2.logistik_masuk GROUP BY status_approval;
-- SELECT status_approval, COUNT(*) FROM bidang2.logistik_keluar GROUP BY status_approval;
