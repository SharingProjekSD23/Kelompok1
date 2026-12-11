package id.bpbd;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Controller
class DashboardKebencanaanController {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();

    DashboardKebencanaanController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // -------------------------------------------------------------------------
    // DASHBOARD
    // -------------------------------------------------------------------------

    @GetMapping("/kebencanaan")
    @ResponseBody
    public String dashboardKebencanaan(
            @RequestParam(defaultValue = "2026") int tahun,
            @RequestParam(defaultValue = "0") int bulan) {

        int tahunSekarang = LocalDate.now().getYear();
        if (tahun < 2000 || tahun > 2100) tahun = tahunSekarang;
        if (bulan < 0 || bulan > 12) bulan = 0;

        LocalDate mulai = bulan == 0
                ? LocalDate.of(tahun, 1, 1)
                : LocalDate.of(tahun, bulan, 1);
        LocalDate akhir = bulan == 0
                ? mulai.plusYears(1)
                : mulai.plusMonths(1);

        Date sqlMulai = Date.valueOf(mulai);
        Date sqlAkhir = Date.valueOf(akhir);

        try {
            Map<String, Object> kpi = queryKpi(sqlMulai, sqlAkhir);
            Map<String, Object> jenisTeratas = queryKpiJenisTeratas(sqlMulai, sqlAkhir);
            Map<String, Object> kecamatanTeratas = queryKpiKecamatanTeratas(sqlMulai, sqlAkhir);
            List<Map<String, Object>> petaKecamatan = queryPetaKecamatan(sqlMulai, sqlAkhir);
            List<Map<String, Object>> tren = queryTren(sqlMulai, sqlAkhir, bulan == 0);
            List<Map<String, Object>> topJenis = queryTopJenis(sqlMulai, sqlAkhir);
            List<Map<String, Object>> topKelurahan = queryTopKelurahan(sqlMulai, sqlAkhir);
            List<Map<String, Object>> heatmapJenisBulan = queryHeatmapJenisBulan(sqlMulai, sqlAkhir);
            List<Map<String, Object>> frekuensiJenis = queryFrekuensiJenis(sqlMulai, sqlAkhir);
            List<Map<String, Object>> rataKerugianJenis = queryRataKerugianJenis(sqlMulai, sqlAkhir);
            List<Map<String, Object>> korbanStacked = queryKorbanStacked(sqlMulai, sqlAkhir);
            List<Map<String, Object>> kkPerJenis = queryKKPerJenis(sqlMulai, sqlAkhir);
            List<Map<String, Object>> terbaru = queryTerbaru();

            StringBuilder body = new StringBuilder(24000);
            body.append(renderHeader(tahun, bulan));
            body.append(renderKpis(kpi, jenisTeratas, kecamatanTeratas));
            body.append(renderChartRows());
            body.append(renderLatestTable(terbaru));
            body.append(renderDashboardScript(
                    tren, topJenis, topKelurahan, heatmapJenisBulan, frekuensiJenis,
                    rataKerugianJenis, korbanStacked, kkPerJenis, petaKecamatan));
            return dashboardShell(body.toString(), tahun, bulan);
        } catch (Exception e) {
            return dashboardShell(
                    "<section class='error-panel'><strong>Dashboard tidak dapat dimuat.</strong><p>"
                            + escape(e.getMessage()) + "</p></section>",
                    tahun, bulan);
        }
    }

    private Map<String, Object> queryKpi(Date mulai, Date akhir) {
        return jdbc.queryForMap("""
            SELECT
                COUNT(DISTINCT id_bencana)::bigint AS total_kejadian,
                COALESCE(SUM(jumlah_jiwa),0)::bigint AS jumlah_jiwa,
                COALESCE(SUM(jumlah_kk),0)::bigint AS jumlah_kk,
                COALESCE(SUM(COALESCE(korban_ps,0)+COALESCE(korban_md,0)
                    +COALESCE(korban_lb,0)+COALESCE(korban_lr,0)),0)::bigint AS total_korban,
                COALESCE(SUM(total_kerugian),0)::numeric AS total_kerugian,
                COUNT(DISTINCT id_wilayah)::bigint AS wilayah_terdampak
            FROM bidang2.v_kejadian_bencana_disetujui
            WHERE tanggal_kejadian >= ? AND tanggal_kejadian < ?
            """, mulai, akhir);
    }

    private Map<String, Object> queryKpiJenisTeratas(Date mulai, Date akhir) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT COALESCE(j.nama_bencana,'Tidak diketahui') AS nama,
                   COUNT(DISTINCT k.id_bencana)::bigint AS total
            FROM bidang2.v_kejadian_bencana_disetujui k
            LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana=k.id_jenis_bencana
            WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
            GROUP BY j.nama_bencana ORDER BY total DESC, nama ASC LIMIT 1
            """, mulai, akhir);
        return rows.isEmpty() ? Map.of("nama", "Belum ada data", "total", 0L) : rows.get(0);
    }

    private Map<String, Object> queryKpiKecamatanTeratas(Date mulai, Date akhir) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT COALESCE(w.kecamatan,'Tidak diketahui') AS nama,
                   COUNT(DISTINCT k.id_bencana)::bigint AS total
            FROM bidang2.v_kejadian_bencana_disetujui k
            LEFT JOIN master.wilayah w ON w.id_wilayah=k.id_wilayah
            WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
            GROUP BY w.kecamatan ORDER BY total DESC, nama ASC LIMIT 1
            """, mulai, akhir);
        return rows.isEmpty() ? Map.of("nama", "Belum ada data", "total", 0L) : rows.get(0);
    }

    /** Semua kecamatan dari master.wilayah, termasuk kecamatan tanpa kejadian pada periode terpilih. */
    private List<Map<String, Object>> queryPetaKecamatan(Date mulai, Date akhir) {
        return jdbc.queryForList("""
            WITH wilayah AS (
                SELECT DISTINCT kecamatan FROM master.wilayah WHERE kecamatan IS NOT NULL
            ), dampak AS (
                SELECT w.kecamatan, COUNT(DISTINCT k.id_bencana)::bigint AS kejadian,
                       COALESCE(SUM(COALESCE(k.korban_ps,0)+COALESCE(k.korban_md,0)
                           +COALESCE(k.korban_lb,0)+COALESCE(k.korban_lr,0)),0)::bigint AS korban,
                       COALESCE(SUM(k.korban_ps),0)::bigint AS ps,
                       COALESCE(SUM(k.korban_md),0)::bigint AS md,
                       COALESCE(SUM(k.korban_lb),0)::bigint AS lb,
                       COALESCE(SUM(k.korban_lr),0)::bigint AS lr,
                       COALESCE(SUM(k.total_kerugian),0)::numeric AS kerugian
                FROM bidang2.v_kejadian_bencana_disetujui k
                JOIN master.wilayah w ON w.id_wilayah=k.id_wilayah
                WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
                GROUP BY w.kecamatan
            )
            SELECT wilayah.kecamatan AS nama,
                   COALESCE(d.kejadian,0)::bigint AS kejadian,
                   COALESCE(d.korban,0)::bigint AS korban,
                   COALESCE(d.ps,0)::bigint AS ps, COALESCE(d.md,0)::bigint AS md,
                   COALESCE(d.lb,0)::bigint AS lb, COALESCE(d.lr,0)::bigint AS lr,
                   COALESCE(d.kerugian,0)::numeric AS kerugian
            FROM wilayah LEFT JOIN dampak d ON LOWER(TRIM(d.kecamatan))=LOWER(TRIM(wilayah.kecamatan))
            ORDER BY wilayah.kecamatan
            """, mulai, akhir);
    }

    /**
     * Tren bulanan untuk filter tahunan dan tren harian untuk filter bulan.
     * Hanya menghitung seluruh kejadian, tanpa pemisahan jenis bencana.
     */
    private List<Map<String, Object>> queryTren(Date mulai, Date akhir, boolean tahunan) {
        return queryPeriodMetric(mulai, akhir, tahunan, "COUNT(k.id_bencana)");
    }

    /**
     * Menghasilkan semua bucket waktu pada rentang terpilih, termasuk bucket bernilai 0.
     * Pada tampilan tahunan bucket adalah bulan; pada tampilan bulanan bucket adalah hari.
     */
    private List<Map<String, Object>> queryPeriodMetric(
            Date mulai, Date akhir, boolean tahunan, String aggregateExpression) {
        String interval = tahunan ? "1 month" : "1 day";
        String format = tahunan ? "YYYY-MM" : "DD";
        String sql = """
            WITH periods AS (
                SELECT generate_series(
                    ?::date,
                    (?::date - INTERVAL '1 day')::date,
                    INTERVAL '%s'
                )::date AS periode
            )
            SELECT TO_CHAR(p.periode, '%s') AS label,
                   COALESCE(%s,0)::numeric AS total
            FROM periods p
            LEFT JOIN bidang2.v_kejadian_bencana_disetujui k
              ON k.tanggal_kejadian >= p.periode
             AND k.tanggal_kejadian < p.periode + INTERVAL '%s'
             AND k.tanggal_kejadian >= ?
             AND k.tanggal_kejadian < ?
            GROUP BY p.periode
            ORDER BY p.periode
            """.formatted(interval, format, aggregateExpression, interval);
        return jdbc.queryForList(sql, mulai, akhir, mulai, akhir);
    }

    private List<Map<String, Object>> queryTopKecamatan(Date mulai, Date akhir) {
        return jdbc.queryForList("""
            SELECT COALESCE(w.kecamatan,'Tidak diketahui') AS label,
                   COUNT(*)::bigint AS total
            FROM bidang2.v_kejadian_bencana_disetujui k
            LEFT JOIN master.wilayah w ON w.id_wilayah = k.id_wilayah
            WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
            GROUP BY w.kecamatan
            ORDER BY total DESC, label
            LIMIT 10
            """, mulai, akhir);
    }

    private List<Map<String, Object>> queryTopJenis(Date mulai, Date akhir) {
        return jdbc.queryForList("""
            SELECT COALESCE(j.nama_bencana,'Tidak diketahui') AS label,
                   COUNT(*)::bigint AS total
            FROM bidang2.v_kejadian_bencana_disetujui k
            LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana = k.id_jenis_bencana
            WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
            GROUP BY j.nama_bencana
            ORDER BY total DESC, label
            LIMIT 10
            """, mulai, akhir);
    }


    /** Top 10 kelurahan dengan kejadian terbanyak; nama kecamatan ikut ditampilkan untuk membedakan nama yang sama. */
    private List<Map<String, Object>> queryTopKelurahan(Date mulai, Date akhir) {
        return jdbc.queryForList("""
            SELECT
                COALESCE(NULLIF(TRIM(w.kelurahan),''),'Tidak diketahui')
                    || ' · ' || COALESCE(NULLIF(TRIM(w.kecamatan),''),'-') AS label,
                COUNT(DISTINCT k.id_bencana)::bigint AS total
            FROM bidang2.v_kejadian_bencana_disetujui k
            LEFT JOIN master.wilayah w ON w.id_wilayah=k.id_wilayah
            WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
            GROUP BY w.kelurahan,w.kecamatan
            ORDER BY total DESC,label ASC
            LIMIT 10
            """, mulai, akhir);
    }

    /** Data heatmap jenis bencana x bulan untuk 10 jenis teratas pada periode terpilih. */
    private List<Map<String, Object>> queryHeatmapJenisBulan(Date mulai, Date akhir) {
        return jdbc.queryForList("""
            WITH top_types AS (
                SELECT k.id_jenis_bencana,
                       COALESCE(j.nama_bencana,'Tidak diketahui') AS label,
                       COUNT(DISTINCT k.id_bencana)::bigint AS total,
                       ROW_NUMBER() OVER (
                           ORDER BY COUNT(DISTINCT k.id_bencana) DESC,
                                    COALESCE(j.nama_bencana,'Tidak diketahui') ASC
                       ) AS ranking
                FROM bidang2.v_kejadian_bencana_disetujui k
                LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana=k.id_jenis_bencana
                WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
                GROUP BY k.id_jenis_bencana,j.nama_bencana
                ORDER BY total DESC,label ASC
                LIMIT 10
            ), months AS (
                SELECT generate_series(1,12)::int AS no_bulan
            )
            SELECT t.label, m.no_bulan,
                   COUNT(DISTINCT k.id_bencana)::bigint AS total
            FROM top_types t
            CROSS JOIN months m
            LEFT JOIN bidang2.v_kejadian_bencana_disetujui k
              ON k.id_jenis_bencana IS NOT DISTINCT FROM t.id_jenis_bencana
             AND EXTRACT(MONTH FROM k.tanggal_kejadian)::int = m.no_bulan
             AND k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
            GROUP BY t.label,t.ranking,m.no_bulan
            ORDER BY t.ranking,m.no_bulan
            """, mulai, akhir, mulai, akhir);
    }

    /** Distribusi frekuensi seluruh jenis; kategori di luar tujuh besar digabung sebagai Jenis lainnya. */
    private List<Map<String, Object>> queryFrekuensiJenis(Date mulai, Date akhir) {
        return jdbc.queryForList("""
            WITH per_type AS (
                SELECT COALESCE(j.nama_bencana,'Tidak diketahui') AS label,
                       COUNT(DISTINCT k.id_bencana)::bigint AS total
                FROM bidang2.v_kejadian_bencana_disetujui k
                LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana=k.id_jenis_bencana
                WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
                GROUP BY j.nama_bencana
            ), ranked AS (
                SELECT label,total,
                       ROW_NUMBER() OVER (ORDER BY total DESC,label ASC) AS rn
                FROM per_type
            )
            SELECT label,total FROM ranked WHERE rn <= 7
            UNION ALL
            SELECT 'Jenis lainnya' AS label, SUM(total)::bigint AS total
            FROM ranked WHERE rn > 7
            HAVING COALESCE(SUM(total),0) > 0
            ORDER BY total DESC,label ASC
            """, mulai, akhir);
    }

    private List<Map<String, Object>> queryRataKerugianJenis(Date mulai, Date akhir) {
        return jdbc.queryForList("""
            SELECT COALESCE(j.nama_bencana,'Tidak diketahui') AS label,
                   AVG(k.total_kerugian) FILTER (
                       WHERE k.total_kerugian IS NOT NULL AND k.total_kerugian > 0
                   )::numeric AS rata
            FROM bidang2.v_kejadian_bencana_disetujui k
            LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana = k.id_jenis_bencana
            WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
            GROUP BY j.nama_bencana
            HAVING COUNT(*) FILTER (WHERE k.total_kerugian > 0) > 0
            ORDER BY rata DESC, label
            LIMIT 10
            """, mulai, akhir);
    }

    private List<Map<String, Object>> queryKorbanStacked(Date mulai, Date akhir) {
        return jdbc.queryForList("""
            SELECT COALESCE(j.nama_bencana,'Tidak diketahui') AS label,
                   COALESCE(SUM(k.korban_ps),0)::bigint AS ps,
                   COALESCE(SUM(k.korban_md),0)::bigint AS md,
                   COALESCE(SUM(k.korban_lb),0)::bigint AS lb,
                   COALESCE(SUM(k.korban_lr),0)::bigint AS lr
            FROM bidang2.v_kejadian_bencana_disetujui k
            LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana = k.id_jenis_bencana
            WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
            GROUP BY j.nama_bencana
            ORDER BY (COALESCE(SUM(k.korban_ps),0)+COALESCE(SUM(k.korban_md),0)
                +COALESCE(SUM(k.korban_lb),0)+COALESCE(SUM(k.korban_lr),0)) DESC
            LIMIT 10
            """, mulai, akhir);
    }

    /** Distribusi waktu kejadian dalam lima rentang operasional. */
    private List<Map<String, Object>> queryWaktuKejadian(Date mulai, Date akhir) {
        return jdbc.queryForList("""
            WITH bucket(label, urutan) AS (
                VALUES ('Dini hari',1), ('Pagi',2), ('Siang',3), ('Sore',4), ('Malam',5)
            ), kejadian AS (
                SELECT CASE
                    WHEN pukul_kejadian::time >= TIME '00:00' AND pukul_kejadian::time < TIME '05:00' THEN 'Dini hari'
                    WHEN pukul_kejadian::time >= TIME '05:00' AND pukul_kejadian::time < TIME '11:00' THEN 'Pagi'
                    WHEN pukul_kejadian::time >= TIME '11:00' AND pukul_kejadian::time < TIME '15:00' THEN 'Siang'
                    WHEN pukul_kejadian::time >= TIME '15:00' AND pukul_kejadian::time < TIME '18:00' THEN 'Sore'
                    ELSE 'Malam'
                END AS label
                FROM bidang2.v_kejadian_bencana_disetujui
                WHERE tanggal_kejadian >= ? AND tanggal_kejadian < ?
                  AND pukul_kejadian IS NOT NULL
            )
            SELECT b.label, COUNT(k.label)::bigint AS total
            FROM bucket b LEFT JOIN kejadian k ON k.label=b.label
            GROUP BY b.label,b.urutan ORDER BY b.urutan
            """, mulai, akhir);
    }

    /** Beban rumah tangga terdampak menurut jenis bencana. */
    private List<Map<String, Object>> queryKKPerJenis(Date mulai, Date akhir) {
        return jdbc.queryForList("""
            SELECT COALESCE(j.nama_bencana,'Tidak diketahui') AS label,
                   COALESCE(SUM(k.jumlah_kk),0)::bigint AS total
            FROM bidang2.v_kejadian_bencana_disetujui k
            LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana=k.id_jenis_bencana
            WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
            GROUP BY j.nama_bencana
            ORDER BY total DESC,label ASC
            LIMIT 8
            """, mulai, akhir);
    }

    /** Bubble plot: frekuensi kejadian dibanding jumlah korban, ukuran titik = kerugian tercatat. */
    private List<Map<String, Object>> queryFrekuensiDampak(Date mulai, Date akhir) {
        return jdbc.queryForList("""
            SELECT COALESCE(j.nama_bencana,'Tidak diketahui') AS label,
                   COUNT(DISTINCT k.id_bencana)::bigint AS kejadian,
                   COALESCE(SUM(COALESCE(k.korban_ps,0)+COALESCE(k.korban_md,0)
                       +COALESCE(k.korban_lb,0)+COALESCE(k.korban_lr,0)),0)::bigint AS korban,
                   COALESCE(SUM(k.total_kerugian),0)::numeric AS kerugian
            FROM bidang2.v_kejadian_bencana_disetujui k
            LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana=k.id_jenis_bencana
            WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
            GROUP BY j.nama_bencana
            ORDER BY kejadian DESC,korban DESC,label ASC
            LIMIT 10
            """, mulai, akhir);
    }

    /** Median jeda dari waktu kejadian sampai waktu laporan, dalam jam; hanya catatan dengan kedua waktu tersedia. */
    private List<Map<String, Object>> queryMedianJedaPelaporan(Date mulai, Date akhir) {
        String elapsedHours = "EXTRACT(EPOCH FROM ((k.tanggal_lapor::timestamp + (k.pukul_lapor::time - TIME '00:00')) "
                + "- (k.tanggal_kejadian::timestamp + (k.pukul_kejadian::time - TIME '00:00')))) / 3600.0";
        String sql = """
            SELECT COALESCE(j.nama_bencana,'Tidak diketahui') AS label,
                   ROUND((PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY %s))::numeric,1) AS median_jam
            FROM bidang2.v_kejadian_bencana_disetujui k
            LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana=k.id_jenis_bencana
            WHERE k.tanggal_kejadian >= ? AND k.tanggal_kejadian < ?
              AND k.tanggal_lapor IS NOT NULL AND k.pukul_lapor IS NOT NULL
              AND k.pukul_kejadian IS NOT NULL
              AND %s >= 0
            GROUP BY j.nama_bencana
            ORDER BY median_jam DESC,label ASC
            LIMIT 8
            """.formatted(elapsedHours, elapsedHours);
        return jdbc.queryForList(sql, mulai, akhir);
    }

    /**
     * Daftar terbaru lintas periode, agar tabel benar-benar menampilkan laporan terbaru
     * yang masuk ke BPBD, bukan hanya laporan pada tahun yang sedang difilter.
     *
     * Kolom yang dipilih berasal dari field form input yang ada pada controller awal.
     */
    private List<Map<String, Object>> queryTerbaru() {
        return jdbc.queryForList("""
            SELECT
                k.id_bencana,
                k.tanggal_lapor,
                k.pukul_lapor,
                k.tanggal_kejadian,
                k.pukul_kejadian,
                COALESCE(j.nama_bencana,'Tidak diketahui') AS jenis_bencana,
                COALESCE(k.sumber_info,'-') AS sumber_info,
                COALESCE(w.kecamatan,'-') AS kecamatan,
                COALESCE(w.kelurahan,'-') AS kelurahan,
                COALESCE(k.rt::text,'-') AS rt,
                COALESCE(k.rw::text,'-') AS rw,
                COALESCE(k.alamat,'-') AS alamat,
                COALESCE(k.maps,'-') AS maps,
                COALESCE(k.link_foto,'-') AS link_foto,
                COALESCE(k.jumlah_kk,0) AS jumlah_kk,
                COALESCE(k.jumlah_jiwa,0) AS jumlah_jiwa,
                COALESCE(k.pemilik_terdampak,'-') AS pemilik_terdampak,
                COALESCE(k.korban_ps,0) AS korban_ps,
                COALESCE(k.korban_md,0) AS korban_md,
                COALESCE(k.korban_lb,0) AS korban_lb,
                COALESCE(k.korban_lr,0) AS korban_lr,
                COALESCE(k.total_kerugian,0) AS total_kerugian,
                COALESCE(k.kronologi,'-') AS kronologi,
                COALESCE(k.no_kontak,'-') AS no_kontak
            FROM bidang2.v_kejadian_bencana_disetujui k
            LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana = k.id_jenis_bencana
            LEFT JOIN master.wilayah w ON w.id_wilayah = k.id_wilayah
            ORDER BY k.tanggal_lapor DESC, k.pukul_lapor DESC,
                     k.tanggal_kejadian DESC, k.pukul_kejadian DESC
            LIMIT 10
            """);
    }

    // -------------------------------------------------------------------------
    // HEADER, KPI, CHART LAYOUT, TABLE
    // -------------------------------------------------------------------------

    private String renderHeader(int tahun, int bulan) {
        StringBuilder b = new StringBuilder();
        b.append("""
            <header class="dashboard-header">
              <div class="header-brand">
                <div class="brand-mark"><span>BPBD</span><i></i></div>
                <div class="header-copy">
                  <div class="eyebrow">BPBD · INCIDENT INTELLIGENCE CENTER</div>
                  <h1>Dashboard Kebencanaan</h1>
                  <p>Monitoring kejadian, dampak masyarakat, dan estimasi kerugian.</p>
                </div>
              </div>
              <form class="header-filter" method="get" action="/kebencanaan">
                <label for="filterTahun">Periode pemantauan</label>
                <div class="filter-controls">
                  <select id="filterTahun" name="tahun" aria-label="Pilih tahun">
            """);
        int startYear = Math.max(2020, LocalDate.now().getYear() - 7);
        for (int y = LocalDate.now().getYear(); y >= startYear; y--) {
            b.append("<option value='").append(y).append("'")
                    .append(y == tahun ? " selected" : "").append(">")
                    .append(y).append("</option>");
        }
        b.append("""
                  </select>
                  <select name="bulan" aria-label="Pilih bulan">
                    <option value="0">Setahun penuh</option>
            """);
        String[] months = {"Januari","Februari","Maret","April","Mei","Juni",
                "Juli","Agustus","September","Oktober","November","Desember"};
        for (int i = 1; i <= 12; i++) {
            b.append("<option value='").append(i).append("'")
                    .append(i == bulan ? " selected" : "").append(">")
                    .append(months[i - 1]).append("</option>");
        }
        b.append("""
                  </select>
                  <button type="submit" class="filter-submit">Terapkan</button>
                </div>
              </form>
            </header>
            """);
        b.append("<div class='period-caption'><span class='live-dot'></span> MENAMPILKAN DATA ")
                .append(bulan == 0 ? "TAHUN " + tahun : months[bulan - 1].toUpperCase() + " " + tahun)
                .append("<span class='period-caption-line'></span><a href='/kejadian'>Lihat seluruh data kejadian ↗</a></div>");
        return b.toString();
    }

    private String renderKpis(Map<String, Object> kpi, Map<String, Object> jenis, Map<String, Object> kecamatan) {
        return """
            <section class="kpi-strip" aria-label="Lima indikator utama">
              %s%s%s%s%s
            </section>
            """.formatted(
                kpiCard("TOTAL KEJADIAN", number(kpi.get("total_kejadian")), "Seluruh kejadian tercatat", "alert"),
                kpiCard("BENCANA TERBANYAK", String.valueOf(jenis.get("nama")) + " · " + number(jenis.get("total")), "Jenis dengan frekuensi tertinggi", "type"),
                kpiCard("KECAMATAN TERDAMPAK", String.valueOf(kecamatan.get("nama")) + " · " + number(kecamatan.get("total")), "Kejadian terbanyak", "area"),
                kpiCard("TOTAL KORBAN", number(kpi.get("total_korban")), "PS · MD · LB · LR", "victim"),
                kpiCard("TOTAL KERUGIAN", rupiahCompact(kpi.get("total_kerugian")), "Estimasi kerugian tercatat", "loss")
            );
    }

    private String kpiCard(String label, String value, String note, String type) {
        return """
            <article class="kpi-card kpi-%s">
              <div class="kpi-top"><span>%s</span><i class="kpi-icon"></i></div>
              <div class="kpi-value">%s</div>
              <div class="kpi-note">%s</div>
            </article>
            """.formatted(type, escape(label), escape(value), escape(note));
    }

    private String renderChartRows() {
        StringBuilder b = new StringBuilder();
        b.append("<section class='chart-row chart-row-primary'>");
        b.append(chartCard("Tren Kejadian Bencana", "Total seluruh kejadian berdasarkan periode. Gunakan scroll atau pinch untuk zoom.", "trendChart", "chart-tall", "trend"));
        b.append(mapCard());
        b.append("</section>");

        b.append("<section class='chart-row chart-row-secondary'>");
        b.append(chartCard("Top 10 Jenis Bencana", "Peringkat jenis bencana berdasarkan frekuensi kejadian.", "typeChart", "chart-medium", "bars"));
        b.append(chartCard("Rata-rata Kerugian per Jenis", "Perbandingan nilai rata-rata kerugian pada kejadian dengan estimasi positif.", "averageLossChart", "chart-medium", "money"));
        b.append(chartCard("Distribusi Korban per Jenis", "Komposisi korban PS, MD, LB, dan LR. Semua kategori ditampilkan horizontal.", "victimStackChart", "chart-medium", "stack"));
        b.append("</section>");

        b.append("<section class='chart-row chart-row-tertiary'>");
        b.append(chartCard("Top 10 Kelurahan Paling Sering Terdampak", "Kelurahan dengan frekuensi kejadian tertinggi; kecamatan dicantumkan sebagai pembeda.", "kelurahanChart", "chart-small", "area"));
        b.append(chartCard("KK Terdampak per Jenis", "Jumlah kepala keluarga terdampak menurut jenis bencana.", "kkByTypeChart", "chart-small", "people"));
        b.append(chartCard("Heatmap Jenis Bencana × Bulan", "Heatmap 10 jenis bencana teratas berdasarkan intensitas kejadian bulanan.", "typeMonthHeatmap", "chart-small", "heatmap"));
        b.append(chartCard("Frekuensi Jenis Bencana", "Proporsi jumlah kejadian dari seluruh jenis bencana pada periode terpilih.", "typeFrequencyChart", "chart-small", "frequency"));
        b.append("</section>");
        return b.toString();
    }

    private String chartCard(String title, String desc, String id, String size, String kind) {
        return """
            <article class="chart-card %s">
              <div class="chart-card-head">
                <div><span class="chart-kicker">%s</span><h2>%s</h2><p>%s</p></div>
                %s
              </div>
              <div class="chart-canvas"><canvas id="%s" aria-label="%s"></canvas></div>
            </article>
            """.formatted(size, kindLabel(kind), escape(title), escape(desc),
                    "trendChart".equals(id) ? "<button type='button' class='chart-reset' data-target='trendChart'>Reset zoom</button>" : "<span class='chart-menu-mark'>•••</span>",
                    escape(id), escape(title));
    }

    private String mapCard() {
        return """
            <article class="chart-card chart-tall map-card">
              <div class="chart-card-head"><div><span class="chart-kicker">GEOGRAPHIC IMPACT</span>
                <h2>Ringkasan Dampak per Kecamatan</h2>
                <p>Peringkat kecamatan berdasarkan metrik yang dipilih.</p></div>
                <select id="mapMetric" class="map-metric" aria-label="Metrik peta">
                  <option value="kejadian">Jumlah kejadian</option><option value="korban">Total korban</option>
                </select>
              </div>
              <div id="districtMap" class="district-map"><div class="map-loading">Memuat peta kecamatan…</div></div>
              <div class="map-legend"><span>Rendah</span><i></i><i></i><i></i><i></i><span>Tinggi</span></div>
              <div id="mapSourceNote" class="map-source-note">Ringkasan dihitung dari data master.wilayah dan kejadian bencana.</div>
            </article>
            """;
    }

    private String kindLabel(String kind) {
        return switch (kind) {
            case "trend" -> "TIME SERIES";
            case "bars" -> "PERBANDINGAN";
            case "money" -> "DAMPAK EKONOMI";
            case "stack" -> "KLASIFIKASI KORBAN";
            default -> "ANALISIS";
        };
    }

    private String renderLatestTable(List<Map<String, Object>> rows) {
        StringBuilder b = new StringBuilder();
        b.append("""
            <section class="latest-section">
              <div class="latest-heading">
                <div><span class="section-kicker">FIELD REPORTS</span><h2>10 Kejadian Terbaru</h2>
                <p>Catatan laporan terbaru yang masuk ke sistem BPBD, lintas periode.</p></div>
                <a href="/kejadian" class="table-link">Buka seluruh data ↗</a>
              </div>
              <div class="table-shell"><div class="table-scroll"><table class="latest-table">
                <thead><tr>
            """);
        String[] headers = {
                "ID","Tgl. Lapor","Pukul Lapor","Tgl. Kejadian","Pukul Kejadian",
                "Jenis Bencana","Sumber Info","Kecamatan","Kelurahan","RT","RW",
                "Alamat","Google Maps","Dokumentasi","KK","Jiwa","Pihak Terdampak",
                "PS","MD","LB","LR","Estimasi Kerugian (Rp)","Kronologi","No. Kontak"
        };
        for (String h : headers) b.append("<th>").append(escape(h)).append("</th>");
        b.append("</tr></thead><tbody>");

        if (rows.isEmpty()) {
            b.append("<tr><td colspan='24' class='empty-cell'>Belum ada catatan kejadian bencana.</td></tr>");
        } else {
            for (Map<String, Object> row : rows) {
                b.append("<tr>");
                appendCell(b, row.get("id_bencana"));
                appendCell(b, row.get("tanggal_lapor"));
                appendCell(b, row.get("pukul_lapor"));
                appendCell(b, row.get("tanggal_kejadian"));
                appendCell(b, row.get("pukul_kejadian"));
                appendCell(b, row.get("jenis_bencana"));
                appendCell(b, row.get("sumber_info"));
                appendCell(b, row.get("kecamatan"));
                appendCell(b, row.get("kelurahan"));
                appendCell(b, row.get("rt"));
                appendCell(b, row.get("rw"));
                appendCell(b, row.get("alamat"));
                appendLinkCell(b, row.get("maps"));
                appendLinkCell(b, row.get("link_foto"));
                appendCell(b, row.get("jumlah_kk"));
                appendCell(b, row.get("jumlah_jiwa"));
                appendCell(b, row.get("pemilik_terdampak"));
                appendCell(b, row.get("korban_ps"));
                appendCell(b, row.get("korban_md"));
                appendCell(b, row.get("korban_lb"));
                appendCell(b, row.get("korban_lr"));
                appendCell(b, row.get("total_kerugian"));
                appendCell(b, row.get("kronologi"));
                appendCell(b, row.get("no_kontak"));
                b.append("</tr>");
            }
        }
        b.append("""
                </tbody></table></div></div>
              <div class="table-footnote"><span>Menampilkan 10 laporan paling baru.</span>
                <span>Geser tabel ke samping untuk melihat seluruh variabel.</span></div>
            </section>
            """);
        return b.toString();
    }

    private void appendCell(StringBuilder b, Object value) {
        b.append("<td>").append(escape(value == null ? "-" : String.valueOf(value))).append("</td>");
    }

    private void appendLinkCell(StringBuilder b, Object value) {
        String url = value == null ? "" : String.valueOf(value).trim();
        if (url.startsWith("https://") || url.startsWith("http://")) {
            b.append("<td><a class='external-cell' href='").append(escape(url))
                    .append("' target='_blank' rel='noopener'>Buka ↗</a></td>");
        } else {
            appendCell(b, url.isBlank() ? "-" : url);
        }
    }

    private String renderFloatingAction() {
        return """
            <button class="floating-add" type="button" id="openIncidentForm" aria-label="Tambah kejadian baru">
              <span class="floating-plus">+</span><span class="floating-label"><strong>Tambah Kejadian</strong><small>Input laporan bencana</small></span>
            </button>
            <div class="incident-modal" id="incidentModal" aria-hidden="true">
              <div class="incident-dialog" role="dialog" aria-modal="true" aria-label="Form input kejadian bencana">
                <div class="incident-modal-head"><strong>Input Kejadian Bencana</strong><button type="button" id="closeIncidentForm" aria-label="Tutup">×</button></div>
                <iframe src="/kebencanaan/input" title="Form input kejadian bencana" loading="lazy"></iframe>
              </div>
            </div>
            """;
    }

    // -------------------------------------------------------------------------
    // CHART DATA SERIALIZATION
    // -------------------------------------------------------------------------

    private String renderDashboardScript(
            List<Map<String, Object>> tren,
            List<Map<String, Object>> topJenis,
            List<Map<String, Object>> topKelurahan,
            List<Map<String, Object>> heatmapJenisBulan,
            List<Map<String, Object>> frekuensiJenis,
            List<Map<String, Object>> rataKerugianJenis,
            List<Map<String, Object>> korbanStacked,
            List<Map<String, Object>> kkPerJenis,
            List<Map<String, Object>> petaKecamatan) {

        String payload = """
            {
              "trendLabels": %s,
              "trendValues": %s,
              "typeLabels": %s,
              "typeValues": %s,
              "avgLossLabels": %s,
              "avgLossValues": %s,
              "victimLabels": %s,
              "psValues": %s,
              "mdValues": %s,
              "lbValues": %s,
              "lrValues": %s,
              "kelurahanLabels": %s,
              "kelurahanValues": %s,
              "kkLabels": %s,
              "kkValues": %s,
              "heatmapRows": %s,
              "frequencyLabels": %s,
              "frequencyValues": %s,
              "mapRows": %s
            }
            """.formatted(
                jsonArray(tren, "label"), jsonNumbers(tren, "total"),
                jsonArray(topJenis, "label"), jsonNumbers(topJenis, "total"),
                jsonArray(rataKerugianJenis, "label"), jsonNullableNumbers(rataKerugianJenis, "rata"),
                jsonArray(korbanStacked, "label"), jsonNumbers(korbanStacked, "ps"),
                jsonNumbers(korbanStacked, "md"), jsonNumbers(korbanStacked, "lb"),
                jsonNumbers(korbanStacked, "lr"),
                jsonArray(topKelurahan, "label"), jsonNumbers(topKelurahan, "total"),
                jsonArray(kkPerJenis, "label"), jsonNumbers(kkPerJenis, "total"),
                jsonRows(heatmapJenisBulan),
                jsonArray(frekuensiJenis, "label"), jsonNumbers(frekuensiJenis, "total"),
                jsonRows(petaKecamatan)
        );

        payload = payload.replace("&", "\\u0026")
                .replace("<", "\\u003c")
                .replace(">", "\\u003e")
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029");

        return "<script type=\"application/json\" id=\"bpbdDashboardData\">"
                + payload
                + "</script><script defer src=\"/js/bpbd-dashboard.js?v=20261209-2\"></script>";
    }

    // -------------------------------------------------------------------------
    // STANDALONE PAGE SHELL & VISUAL SYSTEM
    // -------------------------------------------------------------------------

    private String dashboardShell(String content, int tahun, int bulan) {
        return """
            <!doctype html>
            <html lang="id">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1">
              <meta name="theme-color" content="#f3f6fa">
              <title>Dashboard Kebencanaan | BPBD</title>
              <link rel="preconnect" href="https://fonts.googleapis.com">
              <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
              <link href="https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700;800;900&display=swap" rel="stylesheet">
              %s
              %s
              %s
            </head>
            <body class="bpbd-dashboard" data-theme="light">
              <main class="dashboard-main">
                %s
                <footer class="dashboard-footer">
                  <span>BPBD · Disaster Intelligence Center</span>
                  <span>Dashboard monitoring kejadian dan dampak bencana</span>
                </footer>
              </main>
              %s
              <script defer src="/js/bpbd-ui.js?v=20261209-3"></script>
            </body>
            </html>
            """.formatted(dashboardCss(), dashboardLightOverrides(), dashboardThemeModeCss(), content, themeModeScript());
    }

    private String dashboardLightOverrides() {
        return """
            <style>
            :root{
              color-scheme:light;
              --bg:#f3f6fa;--surface:#ffffff;--surface2:#f8fafc;--surface3:#eef3f8;
              --line:#dfe6ee;--text:#26364b;--muted:#718198;--soft:#52657d;
              --orange:#e96835;--blue:#397eaf;--red:#d84c45;--gold:#c88b32;
              --white:#ffffff;--green:#28998b;
            }
            body.bpbd-dashboard{
              color:#26364b!important;
              background:
                radial-gradient(ellipse at 3% 0%,rgba(233,104,53,.075),transparent 28%),
                radial-gradient(ellipse at 96% 4%,rgba(57,126,175,.075),transparent 31%),
                linear-gradient(145deg,#f7f9fc 0%,#f1f5f9 55%,#f8f7f4 100%)!important;
            }
            .dashboard-header{
              background:linear-gradient(110deg,#fff 0%,#f3f7fc 58%,#fff2eb 100%)!important;
              border-color:#dce5ee!important;box-shadow:0 10px 28px rgba(34,57,82,.08),inset 0 1px #fff!important;
            }
            .dashboard-header:after{border-color:rgba(47,83,120,.10)!important;box-shadow:0 0 0 30px rgba(47,83,120,.025),0 0 0 65px rgba(47,83,120,.018)!important}
            .brand-mark{box-shadow:0 7px 18px rgba(80,65,50,.16),inset 0 1px rgba(255,255,255,.45)!important}
            .header-copy h1{color:#1d3048!important}
            .header-copy p{color:#718198!important}
            .eyebrow,.section-kicker{color:#d9683e!important}
            .header-filter{background:rgba(255,255,255,.88)!important;border-color:#dce5ee!important;box-shadow:0 5px 16px rgba(36,56,78,.05)!important}
            .header-filter label{color:#65758b!important}
            .filter-controls select{background:#fff!important;border-color:#d8e1eb!important;color:#293d55!important}
            .filter-submit{background:linear-gradient(135deg,#ee7847,#d84f3b)!important;box-shadow:0 4px 10px rgba(216,79,59,.16)}
            .period-caption{color:#78899d!important}
            .period-caption-line{background:#d8e1eb!important}
            .period-caption a{color:#3b6e9b!important}.period-caption a:hover{color:#d9683e!important}
            .kpi-card{
              background:linear-gradient(150deg,#fff 0%,#fbfcfe 100%)!important;
              border-color:#e0e7ef!important;
              box-shadow:0 6px 18px rgba(36,57,81,.055),inset 0 1px #fff!important;
            }
            .kpi-card:hover{border-color:#edb59e!important;box-shadow:0 12px 24px rgba(36,57,81,.10)!important}
            .kpi-top{color:#718198!important}
            .kpi-value{color:#1e3149!important;text-shadow:none!important}
            .kpi-note{color:#8492a4!important}
            .chart-card{
              background:linear-gradient(155deg,#fff 0%,#fbfcfe 100%)!important;
              border-color:#dfe6ee!important;
              box-shadow:0 7px 20px rgba(36,57,81,.055),inset 0 1px #fff!important;
            }
            .chart-card:before{background:linear-gradient(90deg,#e96835,rgba(57,126,175,.35),transparent)!important}
            .chart-kicker{color:#d9683e!important}
            .chart-card h2{color:#233750!important}
            .chart-card p{color:#8290a2!important}
            .chart-menu-mark{color:#a5b0bd!important}
            .chart-reset{border-color:#d9e2eb!important;background:#f6f8fb!important;color:#536a84!important}
            .chart-reset:hover{border-color:#e6a184!important;color:#d9683e!important}
            .chart-medium .chart-canvas{height:205px!important}
            .chart-small .chart-canvas{height:185px!important}
            .chart-row-tertiary .chart-card{min-height:242px}
            .chart-runtime-error{border-color:#efc0b7!important;background:#fff7f5!important;color:#a84d40!important}
            .chart-runtime-error strong{color:#8f382e!important}
            .chart-runtime-error small{color:#9c716b!important}
            .map-metric{background:#fff!important;border-color:#d9e2eb!important;color:#2b4059!important}
            .district-map{background:#edf3f8!important;border:1px solid #e1e8ef!important}
            .district-svg-map{background:#edf3f8!important}
            .district-area{stroke:rgba(255,255,255,.95)!important}
            .district-area:hover,.district-area.is-hovered{stroke:#263b54!important;filter:brightness(1.04)!important}
            .district-map-label{fill:#263b54!important;stroke:rgba(255,255,255,.92)!important;stroke-width:3.5px!important}
            .map-zoom-controls button{background:rgba(255,255,255,.96)!important;border-color:#d4dee8!important;color:#344a63!important;box-shadow:0 3px 9px rgba(35,55,78,.13)!important}
            .map-zoom-controls button:hover{background:#e96835!important;color:#fff!important;border-color:#e96835!important}
            .map-loading,.map-empty{background:rgba(255,255,255,.96)!important;border-color:#d9e2eb!important;color:#334a63!important;box-shadow:0 4px 12px rgba(35,55,78,.08)}
            .map-empty small{color:#7b8ca0!important}
            .map-legend{color:#78899d!important}
            .map-legend i:first-of-type{background:#e7edf3!important}
            .map-legend i:nth-of-type(2){background:#f5c18e!important}
            .map-legend i:nth-of-type(3){background:#ed925e!important}
            .map-legend i:nth-of-type(4){background:#d84c45!important}
            .map-source-note{color:#8997a8!important}
            .incident-modal{background:rgba(29,44,62,.42)!important}
            .incident-dialog{background:#fff!important;border-color:#dce5ee!important;box-shadow:0 25px 70px rgba(32,51,73,.23)!important}
            .incident-modal-head{background:#f3f6fa!important;color:#243850!important;border-bottom:1px solid #e0e7ef}
            .incident-modal-head button{background:#e8edf3!important;color:#3b5068!important}
            .incident-dialog iframe{background:#fff!important}
            .latest-section{background:linear-gradient(150deg,#fff,#fbfcfe)!important;border-color:#dfe6ee!important;box-shadow:0 8px 22px rgba(36,57,81,.055)!important}
            .latest-heading h2{color:#22364f!important}
            .latest-heading p{color:#7c8ba0!important}
            .table-link,.external-cell{color:#c75a35!important}
            .table-shell{background:#fff!important;border-color:#dfe6ee!important}
            .latest-table th{background:linear-gradient(100deg,#eaf0f6,#e2eaf2)!important;color:#344a63!important;border-bottom-color:#d5dfe9!important}
            .latest-table td{color:#4f6279!important;border-bottom-color:#edf1f5!important}
            .latest-table tbody tr:nth-child(even){background:#f8fafc!important}
            .latest-table tbody tr:hover{background:#fff3ed!important}
            .empty-cell{color:#8190a2!important}
            .table-footnote{color:#8b98a8!important}
            .floating-add{box-shadow:0 10px 24px rgba(191,73,47,.22),0 0 0 5px rgba(233,104,53,.07)!important}
            .dashboard-footer{color:#8795a6!important}
            .error-panel{background:#fff6f4!important;border-color:#edc2ba!important;color:#963f35!important}
            .error-panel p{color:#966f69!important}
            @media(max-width:560px){
              .dashboard-header{background:linear-gradient(110deg,#fff,#f7f9fc)!important}
            }
            </style>
            """;
    }


    private String dashboardThemeModeCss() {
        return """
            <style>
            .theme-toggle{display:inline-flex;align-items:center;gap:8px;padding:9px 12px;border:1px solid rgba(120,140,170,.25);border-radius:11px;background:rgba(255,255,255,.76);color:#344b64;font:700 10px 'Inter',sans-serif;cursor:pointer;white-space:nowrap;box-shadow:0 5px 14px rgba(35,55,80,.07)}
            .theme-toggle:hover{transform:translateY(-1px)}
            .theme-toggle-icon{font-size:15px;line-height:1}
            body[data-theme="dark"]{color-scheme:dark!important;color:#edf3ff!important;background:radial-gradient(ellipse at 7% -8%,rgba(47,104,255,.22),transparent 30%),radial-gradient(ellipse at 94% 4%,rgba(87,67,220,.17),transparent 31%),linear-gradient(145deg,#030713,#081329 52%,#050918)!important}
            body[data-theme="dark"] .dashboard-header{background:linear-gradient(112deg,rgba(15,28,57,.88),rgba(12,23,49,.76))!important;border-color:rgba(190,211,255,.16)!important;box-shadow:0 18px 50px rgba(0,0,0,.3),inset 0 1px rgba(255,255,255,.1)!important;backdrop-filter:blur(22px) saturate(145%)!important}
            body[data-theme="dark"] .header-copy h1,body[data-theme="dark"] .chart-card h2,body[data-theme="dark"] .latest-heading h2{color:#f5f7ff!important}
            body[data-theme="dark"] .header-copy p,body[data-theme="dark"] .chart-card p,body[data-theme="dark"] .latest-heading p{color:#9eacc9!important}
            body[data-theme="dark"] .eyebrow,body[data-theme="dark"] .section-kicker,body[data-theme="dark"] .chart-kicker{color:#91aaff!important}
            body[data-theme="dark"] .header-filter{background:rgba(5,13,31,.58)!important;border-color:rgba(190,211,255,.16)!important;backdrop-filter:blur(18px)!important}
            body[data-theme="dark"] .header-filter label,body[data-theme="dark"] .kpi-top{color:#aab8d4!important}
            body[data-theme="dark"] .filter-controls select,body[data-theme="dark"] .map-metric{background:rgba(17,30,59,.92)!important;border-color:rgba(190,211,255,.17)!important;color:#eef2ff!important}
            body[data-theme="dark"] .filter-submit{background:linear-gradient(135deg,#7169ff,#397ff4)!important;box-shadow:0 7px 18px rgba(74,101,255,.28)!important}
            body[data-theme="dark"] .period-caption{color:#9aa9c7!important}
            body[data-theme="dark"] .period-caption-line{background:rgba(190,211,255,.18)!important}
            body[data-theme="dark"] .period-caption a,body[data-theme="dark"] .table-link,body[data-theme="dark"] .external-cell{color:#aebfff!important}
            body[data-theme="dark"] .kpi-card,body[data-theme="dark"] .chart-card,body[data-theme="dark"] .latest-section{background:linear-gradient(145deg,rgba(22,36,72,.78),rgba(8,17,40,.78))!important;border-color:rgba(190,211,255,.15)!important;box-shadow:0 14px 36px rgba(0,0,0,.25),inset 0 1px rgba(255,255,255,.09)!important;backdrop-filter:blur(22px) saturate(145%)!important}
            body[data-theme="dark"] .kpi-value{color:#f7f8ff!important}
            body[data-theme="dark"] .kpi-note,body[data-theme="dark"] .map-legend,body[data-theme="dark"] .map-source-note,body[data-theme="dark"] .table-footnote,body[data-theme="dark"] .dashboard-footer{color:#8494b5!important}
            body[data-theme="dark"] .chart-card:before{background:linear-gradient(90deg,#7d8cff,rgba(75,145,255,.3),transparent)!important}
            body[data-theme="dark"] .chart-reset{border-color:rgba(190,211,255,.18)!important;background:rgba(255,255,255,.05)!important;color:#b8c6e6!important}
            body[data-theme="dark"] .district-map,body[data-theme="dark"] .district-svg-map{background:rgba(5,13,31,.66)!important;border-color:rgba(190,211,255,.12)!important}
            body[data-theme="dark"] .district-area{stroke:rgba(202,218,255,.65)!important}
            body[data-theme="dark"] .district-map-label{fill:#f4f6ff!important;stroke:rgba(5,10,24,.9)!important}
            body[data-theme="dark"] .map-zoom-controls button{background:rgba(9,18,40,.9)!important;border-color:rgba(190,211,255,.2)!important;color:#edf2ff!important}
            body[data-theme="dark"] .map-loading,body[data-theme="dark"] .map-empty{background:rgba(7,15,34,.92)!important;border-color:rgba(190,211,255,.18)!important;color:#e1e8ff!important}
            body[data-theme="dark"] .table-shell{background:rgba(5,12,28,.52)!important;border-color:rgba(190,211,255,.14)!important}
            body[data-theme="dark"] .latest-table th{background:rgba(24,39,76,.97)!important;color:#dfe6ff!important;border-bottom-color:rgba(190,211,255,.17)!important}
            body[data-theme="dark"] .latest-table td{color:#c0cbe2!important;border-bottom-color:rgba(190,211,255,.08)!important}
            body[data-theme="dark"] .latest-table tbody tr:nth-child(even){background:rgba(255,255,255,.018)!important}
            body[data-theme="dark"] .latest-table tbody tr:hover{background:rgba(91,119,255,.09)!important}
            body[data-theme="dark"] .incident-modal{background:rgba(2,6,18,.76)!important}
            body[data-theme="dark"] .incident-dialog{background:rgba(13,23,48,.96)!important;border-color:rgba(190,211,255,.22)!important}
            body[data-theme="dark"] .incident-modal-head{background:rgba(27,43,82,.9)!important;color:#f2f5ff!important}
            body[data-theme="dark"] .incident-modal-head button{background:rgba(255,255,255,.08)!important;color:#fff!important}
            body[data-theme="dark"] .incident-dialog iframe{background:#081126!important}
            body[data-theme="dark"] .floating-add{background:linear-gradient(135deg,rgba(105,104,255,.96),rgba(48,121,238,.94))!important;box-shadow:0 12px 32px rgba(45,81,220,.36)!important}
            body[data-theme="dark"] .district-summary-meta{color:#eaf0ff!important}\n            body[data-theme="dark"] .theme-toggle{background:rgba(17,30,59,.78)!important;border-color:rgba(190,211,255,.2)!important;color:#eaf0ff!important}
            @media(max-width:860px){.dashboard-header{flex-wrap:wrap}.theme-toggle{margin-left:auto}}
            </style>
            """;
    }

    private String themeModeScript() {
        return """
            <script>
            (()=>{const key='bpbd-theme',body=document.body;const apply=t=>{t=t==='dark'?'dark':'light';body.dataset.theme=t;document.documentElement.style.colorScheme=t;document.querySelectorAll('[data-theme-toggle]').forEach(b=>{const i=b.querySelector('.theme-toggle-icon'),l=b.querySelector('.theme-toggle-label');if(i)i.textContent=t==='dark'?'☾':'☼';if(l)l.textContent=t==='dark'?'Dark mode':'Day mode';});window.dispatchEvent(new CustomEvent('bpbd-theme-change',{detail:{theme:t}}));};let saved='light';try{saved=localStorage.getItem(key)||'light'}catch(e){}apply(saved);document.addEventListener('click',e=>{const b=e.target.closest('[data-theme-toggle]');if(!b)return;const t=body.dataset.theme==='dark'?'light':'dark';try{localStorage.setItem(key,t)}catch(e){}apply(t);});})();
            </script>
            """;
    }

    private String dashboardCss() {
        return """
            <style>
            :root {
              color-scheme:dark;
              --bg:#080f1a; --surface:#101c2b; --surface2:#142337;
              --surface3:#192b40; --line:rgba(173,194,219,.13);
              --text:#edf3fa; --muted:#91a4bb; --soft:#b9c7d8;
              --orange:#f47745; --blue:#5489c3; --red:#e65f52;
              --gold:#e4ad53; --white:#f5f7fa; --green:#55a99a;
            }
            *{box-sizing:border-box}
            html{scroll-behavior:smooth}
            body.bpbd-dashboard{
              margin:0;min-height:100vh;color:var(--text);
              background:
                radial-gradient(ellipse at 7% -8%,rgba(244,119,69,.19),transparent 29%),
                radial-gradient(ellipse at 94% 4%,rgba(72,119,177,.20),transparent 31%),
                radial-gradient(ellipse at 52% 45%,rgba(177,52,47,.07),transparent 38%),
                linear-gradient(145deg,#080f1a 0%,#0b1726 48%,#0a111d 100%);
              font-family:'Inter','Helvetica Neue',Arial,sans-serif;
              font-size:12px;line-height:1.5;
            }
            a{color:inherit}
            .dashboard-main{width:100%;max-width:none;margin:0 auto;padding:22px 26px 32px}
            .dashboard-header{
              min-height:82px;display:flex;align-items:center;justify-content:space-between;
              gap:16px;padding:13px 17px;margin-bottom:10px;position:relative;overflow:hidden;
              border:1px solid rgba(255,255,255,.12);border-radius:17px;
              background:linear-gradient(112deg,rgba(19,35,54,.98) 0%,rgba(25,48,74,.97) 48%,rgba(91,39,39,.88) 100%);
              box-shadow:0 16px 36px rgba(0,0,0,.22),inset 0 1px rgba(255,255,255,.07);
            }
            .dashboard-header:after{
              content:"";position:absolute;width:260px;height:260px;right:24%;top:-195px;
              border:1px solid rgba(255,255,255,.12);border-radius:50%;
              box-shadow:0 0 0 30px rgba(255,255,255,.025),0 0 0 65px rgba(255,255,255,.018);
              pointer-events:none;
            }
            .header-brand{display:flex;align-items:center;gap:15px;min-width:0;position:relative;z-index:1}
            .brand-mark{
              width:52px;height:52px;flex:0 0 52px;border-radius:14px;display:grid;place-items:center;
              position:relative;overflow:hidden;background:linear-gradient(145deg,#f47745,#b83d32 55%,#243d5d);
              box-shadow:0 7px 18px rgba(0,0,0,.23),inset 0 1px rgba(255,255,255,.35);
            }
            .brand-mark span{font-size:11px;font-weight:800;letter-spacing:.8px;color:#fff;z-index:1}
            .brand-mark i{position:absolute;width:60px;height:60px;border:1px solid rgba(255,255,255,.28);border-radius:50%;right:-32px;bottom:-35px}
            .header-copy{min-width:0}
            .eyebrow,.section-kicker{font-size:9px;letter-spacing:1.65px;font-weight:800;color:#f6a17b}
            .header-copy h1{font-size:clamp(20px,2.2vw,27px);letter-spacing:-.7px;line-height:1.2;margin:5px 0 4px;color:#fff}
            .header-copy p{font-size:10px;color:#aebed0;margin:0}
            .header-filter{position:relative;z-index:2;min-width:260px;padding:10px 11px;border-radius:12px;border:1px solid rgba(255,255,255,.14);background:rgba(5,14,25,.31);backdrop-filter:blur(12px)}
            .header-filter label{display:block;color:#b9c8d8;font-size:9px;font-weight:700;letter-spacing:.5px;margin:0 0 6px}
            .filter-controls{display:flex;gap:6px}
            .filter-controls select{min-width:0;flex:1;width:1%;padding:8px 9px;border:1px solid rgba(255,255,255,.13);border-radius:7px;background:#14263a;color:#f0f5fa;font:600 10px 'Inter',sans-serif;outline:none}
            .filter-submit{border:0;border-radius:7px;padding:0 11px;background:linear-gradient(135deg,#f47745,#d84d37);color:white;font:800 9px 'Inter',sans-serif;cursor:pointer;white-space:nowrap}
            .filter-submit:hover{filter:brightness(1.1);transform:translateY(-1px)}
            .period-caption{display:flex;align-items:center;gap:8px;margin:0 3px 14px;color:#8fa3b9;font-size:8px;font-weight:800;letter-spacing:1.1px}
            .live-dot{width:6px;height:6px;border-radius:50%;background:#55b89d;box-shadow:0 0 0 4px rgba(85,184,157,.12)}
            .period-caption-line{height:1px;width:30px;background:rgba(255,255,255,.13)}
            .period-caption a{margin-left:auto;text-decoration:none;color:#d2deeb;font-size:9px;letter-spacing:0;font-weight:600}
            .period-caption a:hover{color:#f6a17b}
            .kpi-strip{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:9px;margin:0 0 15px}
            .kpi-card{
              min-width:0;min-height:103px;position:relative;overflow:visible;padding:12px 13px 10px;
              border:1px solid var(--line);border-radius:12px;
              background:linear-gradient(145deg,rgba(22,39,59,.96),rgba(14,27,43,.96));
              box-shadow:0 7px 18px rgba(0,0,0,.15),inset 0 1px rgba(255,255,255,.035);
              transition:transform .18s,border-color .18s,box-shadow .18s;
            }
            .kpi-card:hover{transform:translateY(-3px);border-color:rgba(244,119,69,.38);box-shadow:0 12px 23px rgba(0,0,0,.24)}
            .kpi-top{display:flex;align-items:center;justify-content:space-between;gap:6px;color:#91a5bc;font-size:8px;font-weight:800;letter-spacing:.7px}
            .kpi-icon{width:7px;height:7px;border-radius:2px;background:var(--orange);box-shadow:0 0 12px rgba(244,119,69,.4)}
            .kpi-victim .kpi-icon{background:var(--red)}.kpi-home .kpi-icon{background:var(--gold)}
            .kpi-loss .kpi-icon{background:var(--gold)}.kpi-area .kpi-icon{background:var(--blue)}
            .kpi-value{font-size:clamp(21px,2vw,28px);line-height:1.1;font-weight:800;letter-spacing:-1px;color:#fff;margin:10px 0 4px;white-space:nowrap;overflow:visible;text-shadow:0 3px 13px rgba(0,0,0,.45)}
            .kpi-note{font-size:8px;color:#748aa2;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
            .kpi-type .kpi-value,.kpi-area .kpi-value{font-size:clamp(14px,1.2vw,18px);letter-spacing:-.25px;white-space:normal;line-height:1.25;min-height:31px}
            .chart-row{display:grid;gap:11px;margin-bottom:11px;min-width:0}
            .chart-row-primary{grid-template-columns:minmax(0,1.45fr) minmax(0,1fr)}
            .chart-row-secondary{grid-template-columns:repeat(3,minmax(0,1fr))}
            .chart-row-tertiary{grid-template-columns:repeat(4,minmax(0,1fr))}
            .chart-card{
              min-width:0;overflow:hidden;padding:14px 15px 12px;border-radius:13px;
              border:1px solid var(--line);
              background:linear-gradient(150deg,rgba(19,34,52,.97),rgba(14,26,41,.98));
              box-shadow:0 8px 21px rgba(0,0,0,.16),inset 0 1px rgba(255,255,255,.025);
              position:relative;
            }
            .chart-card:before{content:"";position:absolute;left:0;top:0;width:54px;height:2px;background:linear-gradient(90deg,var(--orange),transparent)}
            .chart-card-head{display:flex;justify-content:space-between;gap:8px;align-items:flex-start;min-height:56px}
            .chart-kicker{font-size:7px;font-weight:800;letter-spacing:1.15px;color:#e78b64}
            .chart-card h2{font-size:12px;font-weight:800;line-height:1.35;color:#e9f0f7;margin:4px 0 3px;letter-spacing:-.15px}
            .chart-card p{font-size:8px;line-height:1.5;color:#7f93aa;margin:0;max-width:440px}
            .chart-menu-mark{color:#637a94;letter-spacing:2px;font-size:9px;padding-top:2px}
            .chart-reset{border:1px solid rgba(173,194,219,.17);border-radius:6px;background:rgba(255,255,255,.035);color:#9db0c6;padding:4px 7px;font:600 8px 'Inter',sans-serif;cursor:pointer}
            .chart-reset:hover{border-color:rgba(244,119,69,.45);color:#f6a17b}
            .chart-canvas{height:220px;position:relative;margin-top:8px;min-height:0}
            .chart-canvas canvas{display:block!important;width:100%!important;height:100%!important}
            .chart-runtime-error{display:flex;align-items:center;justify-content:center;flex-direction:column;gap:6px;height:100%;min-height:95px;padding:15px;text-align:center;border:1px dashed rgba(230,95,82,.28);border-radius:9px;background:rgba(120,38,38,.08);color:#e6a49c;font-size:9px;line-height:1.6}
            .chart-runtime-error strong{font-size:10px;color:#ffd0c8}
            .chart-runtime-error small{color:#a88d91;font-size:8px;max-width:420px}
            .map-metric{max-width:145px;padding:6px 8px;border:1px solid var(--line);border-radius:7px;background:#14263a;color:#e9f0f7;font:600 9px 'Inter',sans-serif}
            .district-map{height:260px;min-height:230px;border-radius:9px;overflow:hidden;background:#0b1725;position:relative;margin-top:7px}
            .district-svg-map{display:block;width:100%;height:100%;touch-action:none;cursor:grab;background:#0a1725}
            .district-svg-map.is-panning{cursor:grabbing}
            .district-area{cursor:pointer;stroke:rgba(226,238,249,.72);stroke-width:.85;vector-effect:non-scaling-stroke;transition:fill .16s,fill-opacity .16s,stroke .16s}
            .district-area:hover,.district-area.is-hovered{stroke:#fff;stroke-width:2;filter:brightness(1.18)}
            .district-map-label{font:600 11px 'Inter',Arial,sans-serif;fill:rgba(246,249,252,.94);paint-order:stroke;stroke:rgba(7,15,25,.82);stroke-width:3px;stroke-linejoin:round;pointer-events:none}
            .map-zoom-controls{position:absolute;right:9px;top:9px;z-index:4;display:flex;flex-direction:column;gap:4px}
            .map-zoom-controls button{width:26px;height:25px;border:1px solid rgba(255,255,255,.17);border-radius:6px;background:rgba(7,16,27,.9);color:#ecf3fa;font:700 14px 'Inter',sans-serif;cursor:pointer;box-shadow:0 3px 8px rgba(0,0,0,.2)}
            .map-zoom-controls button:hover{background:#f47745;border-color:#f47745}
            .map-loading,.map-empty{position:absolute;z-index:500;left:12px;right:12px;top:12px;padding:10px 12px;border:1px solid rgba(255,255,255,.12);border-radius:8px;background:rgba(8,15,26,.9);color:#dce7f2;font-size:9px}
            .map-empty{top:auto;bottom:12px;max-width:390px;line-height:1.6}.map-empty small{display:block;color:#9eb0c4;margin-top:4px}
            .map-legend{display:flex;align-items:center;gap:5px;margin-top:7px;color:#879bb2;font-size:8px}
            .map-legend i{width:25px;height:6px;border-radius:3px;background:#24374b}.map-legend i:nth-of-type(2){background:#735039}.map-legend i:nth-of-type(3){background:#b86a35}.map-legend i:nth-of-type(4){background:#d94f38}
            .map-source-note{margin-top:5px;color:#627a94;font-size:7px;line-height:1.45}
            .district-summary-list{display:grid;gap:10px;padding:10px 12px;max-height:100%;overflow:auto}
            .district-summary-row{min-width:0}
            .district-summary-meta{display:flex;align-items:center;gap:8px;font-size:9px;color:#263b54;margin-bottom:5px}
            .district-summary-rank{display:grid;place-items:center;width:19px;height:19px;border-radius:6px;background:rgba(105,126,255,.13);color:#7188ee;font-weight:800;flex:0 0 19px}
            .district-summary-name{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
            .district-summary-meta strong{font-size:10px;font-weight:800}
            .district-summary-track{height:6px;border-radius:20px;background:rgba(120,140,170,.13);overflow:hidden;margin-left:27px}
            .district-summary-track i{display:block;height:100%;border-radius:20px;background:linear-gradient(90deg,#5d85ff,#a16dff)}
            .district-summary-foot{padding:5px 12px 10px;color:#8a98ae;font-size:8px;line-height:1.45}
            .chart-small .chart-canvas canvas#typeMonthHeatmap{object-fit:contain}
            .incident-modal{display:none;position:fixed;inset:0;z-index:1200;padding:3vh 3vw;background:rgba(2,8,15,.78);backdrop-filter:blur(8px)}
            .incident-modal.is-open{display:grid;place-items:center}.incident-dialog{width:min(1120px,96vw);height:min(92vh,900px);background:#0e1b2a;border:1px solid rgba(255,255,255,.15);border-radius:14px;overflow:hidden;box-shadow:0 25px 80px rgba(0,0,0,.55);display:flex;flex-direction:column}
            .incident-modal-head{height:44px;flex:0 0 44px;display:flex;align-items:center;justify-content:space-between;padding:0 14px;background:#15283d;color:#f2f6fb;font-size:11px}
            .incident-modal-head button{border:0;background:rgba(255,255,255,.08);color:#fff;border-radius:7px;width:27px;height:27px;font-size:20px;cursor:pointer}
            .incident-dialog iframe{border:0;width:100%;height:100%;background:#0b1522}
            body.modal-open{overflow:hidden}
            .floating-add{cursor:pointer;font-family:'Inter','Helvetica Neue',Arial,sans-serif}
            .chart-tall .chart-canvas{height:218px}
            .chart-medium .chart-canvas{height:185px}
            .chart-small{padding:12px 12px 10px}
            .chart-small .chart-card-head{min-height:57px}
            .chart-small h2{font-size:10px}
            .chart-small p{font-size:7px}
            .chart-small .chart-canvas{height:142px;margin-top:6px}
            .latest-section{
              margin-top:18px;padding:17px;border:1px solid var(--line);border-radius:14px;
              background:linear-gradient(150deg,rgba(19,34,52,.98),rgba(12,23,37,.99));
              box-shadow:0 9px 24px rgba(0,0,0,.17);
            }
            .latest-heading{display:flex;justify-content:space-between;align-items:flex-end;gap:12px;margin-bottom:12px}
            .latest-heading h2{font-size:16px;color:#f1f5fa;margin:4px 0 3px;letter-spacing:-.4px}
            .latest-heading p{font-size:9px;color:#8195ac;margin:0}
            .table-link{font-size:9px;font-weight:700;text-decoration:none;color:#f49a72;white-space:nowrap}
            .table-shell{border:1px solid rgba(173,194,219,.13);border-radius:9px;overflow:hidden;background:#0c1725}
            .table-scroll{overflow:auto;max-height:530px}
            .latest-table{border-collapse:separate;border-spacing:0;width:100%;min-width:2100px;font-size:9px}
            .latest-table th{position:sticky;top:0;z-index:2;text-align:left;padding:10px 11px;background:linear-gradient(100deg,#1b3048,#263d59);color:#dce7f2;font-size:8px;font-weight:800;letter-spacing:.45px;white-space:nowrap;border-bottom:1px solid rgba(255,255,255,.11)}
            .latest-table td{padding:9px 11px;color:#b9c8d8;vertical-align:top;border-bottom:1px solid rgba(173,194,219,.08);max-width:250px;min-width:75px;overflow-wrap:anywhere}
            .latest-table tbody tr:nth-child(even){background:rgba(255,255,255,.018)}
            .latest-table tbody tr:hover{background:rgba(244,119,69,.075)}
            .external-cell{color:#f49a72;text-decoration:none;font-weight:700}
            .empty-cell{text-align:center!important;padding:28px!important;color:#8094aa!important}
            .table-footnote{display:flex;justify-content:space-between;gap:10px;margin-top:9px;color:#687e96;font-size:8px}
            .floating-add{
              position:fixed;right:25px;bottom:24px;z-index:1000;display:flex;align-items:center;gap:10px;
              padding:9px 15px 9px 9px;border:1px solid rgba(255,255,255,.24);border-radius:13px;
              color:#fff;text-decoration:none;
              background:linear-gradient(125deg,#f47745 0%,#d94f38 56%,#9f3036 100%);
              box-shadow:0 10px 30px rgba(0,0,0,.42),0 0 0 5px rgba(244,119,69,.09);
              transition:transform .18s,box-shadow .18s;
            }
            .floating-add:hover{transform:translateY(-3px);box-shadow:0 15px 34px rgba(0,0,0,.5),0 0 0 6px rgba(244,119,69,.12)}
            .floating-plus{width:34px;height:34px;display:grid;place-items:center;border-radius:9px;background:rgba(255,255,255,.17);font-size:24px;font-weight:400;line-height:1}
            .floating-label{display:flex;flex-direction:column;gap:1px}
            .floating-label strong{font-size:10px;font-weight:800}
            .floating-label small{font-size:8px;color:rgba(255,255,255,.78)}
            .dashboard-footer{display:flex;justify-content:space-between;gap:10px;padding:18px 3px 3px;color:#60758c;font-size:8px}
            .error-panel{padding:20px;border:1px solid rgba(230,95,82,.3);border-radius:12px;background:rgba(130,38,38,.13);color:#f1c2bd}
            .error-panel p{color:#b7a4a4;overflow-wrap:anywhere}
            @media(max-width:1150px){
              .kpi-strip{grid-template-columns:repeat(5,minmax(175px,1fr));overflow-x:auto;padding-bottom:4px}
              .chart-row-tertiary{grid-template-columns:repeat(2,minmax(0,1fr))}
              .chart-small .chart-canvas{height:185px}
            }
            @media(max-width:850px){
              .dashboard-header{align-items:flex-start;flex-direction:column}
              .header-filter{width:100%;min-width:0}
              .chart-row-primary{grid-template-columns:1fr}
              .district-map{height:245px}
              .chart-row-secondary{grid-template-columns:repeat(2,minmax(0,1fr))}
              .chart-row-secondary .chart-card:last-child{grid-column:1/-1}
              .chart-row-secondary .chart-card:last-child .chart-canvas{height:245px}
            }
            @media(max-width:560px){
              .dashboard-main{width:100%;padding:12px 11px 26px}
              .dashboard-header{padding:15px;border-radius:13px;gap:13px}
              .brand-mark{width:43px;height:43px;flex-basis:43px}
              .header-copy h1{font-size:20px}
              .header-copy p{font-size:9px}
              .filter-controls{flex-wrap:wrap}
              .filter-controls select{min-width:calc(50% - 4px)}
              .filter-submit{min-height:31px}
              .kpi-strip{grid-template-columns:repeat(5,minmax(155px,1fr));overflow-x:auto;gap:7px}
              .kpi-card{min-height:92px;padding:10px}
              .kpi-value{font-size:22px}
              .chart-row-secondary,.chart-row-tertiary{grid-template-columns:1fr}
              .chart-row-secondary .chart-card:last-child{grid-column:auto}
              .chart-row-secondary .chart-card:last-child .chart-canvas{height:220px}
              .chart-tall .chart-canvas{height:225px}
              .chart-medium .chart-canvas,.chart-small .chart-canvas{height:205px}
              .latest-section{padding:12px}
              .latest-heading{align-items:flex-start;flex-direction:column}
              .table-footnote{flex-direction:column}
              .floating-add{right:13px;bottom:13px;padding:8px}
              .floating-label strong{font-size:9px}
              .dashboard-footer{padding-bottom:60px;flex-direction:column}
            }
            @media(prefers-reduced-motion:reduce){*{scroll-behavior:auto!important;transition:none!important}}
            </style>
            """;
    }

    // -------------------------------------------------------------------------
    // INPUT FORM
    // -------------------------------------------------------------------------

    @GetMapping("/kebencanaan/input")
    @ResponseBody
    public String formInputKebencanaan() {
        try {
            List<Map<String, Object>> jenis = jdbc.queryForList("""
                SELECT id_jenis_bencana AS id, nama_bencana AS nama
                FROM master.jenis_bencana ORDER BY nama_bencana
                """);
            List<Map<String, Object>> wilayah = jdbc.queryForList("""
                SELECT id_wilayah AS id,
                       CONCAT(COALESCE(kecamatan,''),' / ',COALESCE(kelurahan,'')) AS nama
                FROM master.wilayah ORDER BY kecamatan, kelurahan
                """);

            StringBuilder opsiJenis = new StringBuilder("<option value=''>Pilih jenis bencana</option>");
            for (Map<String, Object> r : jenis) {
                opsiJenis.append("<option value='").append(escape(String.valueOf(r.get("id"))))
                        .append("'>").append(escape(String.valueOf(r.get("nama")))).append("</option>");
            }
            StringBuilder opsiWilayah = new StringBuilder("<option value=''>Pilih kecamatan / kelurahan</option>");
            for (Map<String, Object> r : wilayah) {
                opsiWilayah.append("<option value='").append(escape(String.valueOf(r.get("id"))))
                        .append("'>").append(escape(String.valueOf(r.get("nama")))).append("</option>");
            }

            String today = LocalDate.now().toString();
            String now = java.time.LocalTime.now().withSecond(0).withNano(0).toString();
            if (now.length() == 5) now += ":00";

            String html = """
                <!doctype html><html lang="id"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <meta name="theme-color" content="#0a1422">
                <title>Input Kejadian Bencana | BPBD</title>
                <link rel="preconnect" href="https://fonts.googleapis.com">
                <link href="https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700;800;900&display=swap" rel="stylesheet">
                <style>
                :root{color-scheme:dark;--bg:#091321;--panel:#122136;--panel2:#172941;--line:rgba(173,194,219,.15);--text:#edf3fa;--muted:#91a4bb;--orange:#f47745;--red:#d94f43;--blue:#5489c3;--gold:#e4ad53}
                *{box-sizing:border-box}
                body{margin:0;min-height:100vh;background:radial-gradient(ellipse at 8% 0%,rgba(244,119,69,.17),transparent 30%),radial-gradient(ellipse at 95% 5%,rgba(72,119,177,.18),transparent 31%),linear-gradient(145deg,#080f1a,#0d1a2a);color:var(--text);font:12px/1.55 'Inter','Helvetica Neue',Arial,sans-serif}
                .form-page{width:min(100% - 32px,1000px);margin:0 auto;padding:22px 0 45px}
                .form-top{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:15px}
                .back-link{color:#f39a73;text-decoration:none;font-weight:700;font-size:10px}
                .form-status{padding:6px 10px;border:1px solid var(--line);border-radius:20px;color:#a8bbd0;font-size:8px;letter-spacing:.7px;font-weight:800}
                .form-hero{padding:19px 22px;margin-bottom:13px;border:1px solid rgba(255,255,255,.12);border-radius:15px;background:linear-gradient(110deg,#172b43,#1c3b5d 62%,#642f32);box-shadow:0 13px 28px rgba(0,0,0,.2)}
                .form-hero .eyebrow{font-size:8px;color:#f4a17b;font-weight:800;letter-spacing:1.5px}
                .form-hero h1{font-size:23px;margin:6px 0 4px;letter-spacing:-.6px}
                .form-hero p{font-size:10px;color:#bdcad8;margin:0}
                .form-shell{overflow:hidden;border:1px solid var(--line);border-radius:14px;background:linear-gradient(150deg,#132238,#101c2d);box-shadow:0 12px 30px rgba(0,0,0,.2)}
                .form-intro{display:flex;justify-content:space-between;align-items:center;gap:12px;padding:14px 18px;border-bottom:1px solid var(--line)}
                .form-intro h2{font-size:13px;margin:0;color:#f0f5fa}.form-intro p{font-size:9px;color:#8fa3b9;margin:3px 0 0}
                .form-badge{font-size:8px;padding:5px 8px;border-radius:6px;color:#f6ad8b;background:rgba(244,119,69,.11);border:1px solid rgba(244,119,69,.2);white-space:nowrap}
                .form-section{padding:15px 18px;border-bottom:1px solid var(--line)}
                .section-title{display:flex;align-items:center;gap:9px;margin-bottom:12px}
                .step{width:23px;height:23px;display:grid;place-items:center;border-radius:7px;background:linear-gradient(135deg,rgba(244,119,69,.24),rgba(84,137,195,.2));color:#f6a17b;font-size:9px;font-weight:800}
                .section-title h3{font-size:10px;letter-spacing:.8px;text-transform:uppercase;margin:0;color:#dce7f2}
                .form-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:11px 12px}
                .field{min-width:0}.field.span2{grid-column:span 2}.field.span4{grid-column:1/-1}
                .field label,.victim label{display:block;margin:0 0 5px;color:#9fb1c5;font-size:9px;font-weight:700}
                .field input,.field select,.field textarea,.victim input{
                  width:100%;min-width:0;padding:9px 10px;border:1px solid rgba(173,194,219,.17);border-radius:8px;
                  background:#0d1928;color:#e8eff7;font:10px 'Inter',sans-serif;outline:none;transition:border .15s,box-shadow .15s;
                }
                .field input:focus,.field select:focus,.field textarea:focus,.victim input:focus{border-color:#e87950;box-shadow:0 0 0 3px rgba(244,119,69,.1)}
                .field textarea{min-height:70px;resize:vertical;line-height:1.5}
                .field input::placeholder,.field textarea::placeholder{color:#657b94}
                .help{font-size:8px;color:#71869e;margin-top:5px}
                .victims{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:8px}
                .victim{padding:9px;border:1px solid var(--line);border-radius:9px;background:rgba(255,255,255,.025)}
                .victim label{font-size:8px;letter-spacing:.45px;text-transform:uppercase}
                .victim:nth-child(1){border-top:2px solid #55a99a}.victim:nth-child(2){border-top:2px solid #e65f52}
                .victim:nth-child(3){border-top:2px solid #e4ad53}.victim:nth-child(4){border-top:2px solid #5489c3}
                .form-footer{display:flex;justify-content:space-between;align-items:center;gap:10px;padding:13px 18px;background:rgba(4,12,21,.25)}
                .footer-note{font-size:8px;color:#7f93aa}
                .form-actions{display:flex;gap:7px}
                .btn{display:inline-flex;align-items:center;justify-content:center;padding:9px 13px;border-radius:8px;text-decoration:none;border:1px solid transparent;font:800 9px 'Inter',sans-serif;cursor:pointer}
                .btn-cancel{color:#b7c5d5;background:#1b2c41;border-color:var(--line)}
                .btn-save{color:#fff;background:linear-gradient(120deg,#f47745,#d94f43);box-shadow:0 6px 15px rgba(217,79,67,.18)}
                .btn:hover{filter:brightness(1.1);transform:translateY(-1px)}
                @media(max-width:760px){.form-grid{grid-template-columns:repeat(2,minmax(0,1fr))}.field.span4{grid-column:1/-1}}
                @media(max-width:520px){.form-page{width:calc(100% - 20px);padding-top:12px}.form-hero{padding:16px}.form-hero h1{font-size:20px}.form-section,.form-intro,.form-footer{padding:12px}.form-grid{grid-template-columns:1fr}.field.span2,.field.span4{grid-column:auto}.victims{grid-template-columns:repeat(2,minmax(0,1fr))}.form-footer{align-items:flex-start;flex-direction:column}.form-actions{width:100%}.form-actions .btn{flex:1}}
                </style>
                <style>
                :root{color-scheme:light;--bg:#f3f6fa;--panel:#fff;--panel2:#f8fafc;--line:#dfe6ee;--text:#26364b;--muted:#718198;--orange:#e96835;--red:#d84c45;--blue:#397eaf;--gold:#c88b32}
                body{background:radial-gradient(ellipse at 5% 0%,rgba(233,104,53,.07),transparent 30%),radial-gradient(ellipse at 95% 4%,rgba(57,126,175,.07),transparent 31%),#f3f6fa;color:#26364b}
                .form-top .back-link{color:#3b6e9b}
                .form-status{background:#fff;border-color:#dfe6ee;color:#718198}
                .form-hero{background:linear-gradient(110deg,#fff 0%,#f2f7fc 60%,#fff1e9 100%);border-color:#dfe6ee;box-shadow:0 10px 24px rgba(36,57,81,.07)}
                .form-hero h1{color:#20344d}
                .form-hero p{color:#718198}
                .form-hero .eyebrow{color:#d9683e}
                .form-shell{background:#fff;border-color:#dfe6ee;box-shadow:0 12px 30px rgba(36,57,81,.07)}
                .form-intro{background:#f9fbfd;border-bottom-color:#e8edf3}
                .form-intro h2{color:#253a54}
                .form-intro p{color:#7a899c}
                .form-badge{background:#fff2eb;border-color:#f3d6c7;color:#c45b34}
                .form-section{border-bottom-color:#e9eef3}
                .section-title h3{color:#2a405b}
                .step{background:#fff1e9;color:#d9683e;border:1px solid #f1d4c5}
                .field label{color:#5e7188}
                .form-grid input,.form-grid select,.form-grid textarea{background:#fbfcfe;border-color:#d9e2eb;color:#263b54}
                .form-grid input::placeholder,.form-grid textarea::placeholder{color:#9aa7b6}
                .form-grid input:focus,.form-grid select:focus,.form-grid textarea:focus{background:#fff;border-color:#e58a61;box-shadow:0 0 0 3px rgba(233,104,53,.10)}
                .victim{background:#f8fafc;border-color:#e3e9f0}
                .victim label{color:#748399}
                .victim input{background:#fff;border-color:#dfe6ee;color:#263b54}
                .help,.footer-note{color:#8290a2}
                .form-footer{background:#f8fafc;border-top-color:#e5ebf1}
                .btn-cancel{background:#edf2f7;border-color:#dfe6ee;color:#546981}
                .btn-save{background:linear-gradient(120deg,#ee7847,#d84c45);box-shadow:0 6px 15px rgba(217,79,67,.16)}
                .btn:hover{filter:brightness(1.02);transform:translateY(-1px)}
                </style>
<style>
.theme-toggle{display:inline-flex;align-items:center;gap:8px;padding:8px 11px;border:1px solid rgba(120,140,170,.25);border-radius:10px;background:rgba(255,255,255,.78);color:#344b64;font:700 10px 'Inter',sans-serif;cursor:pointer}
.theme-toggle-icon{font-size:15px}
body[data-theme="dark"]{color-scheme:dark!important;background:radial-gradient(ellipse at 8% 0%,rgba(64,112,255,.18),transparent 31%),radial-gradient(ellipse at 95% 5%,rgba(95,72,220,.15),transparent 32%),linear-gradient(145deg,#030713,#0b1730 60%,#050918)!important;color:#edf3ff!important}
body[data-theme="dark"] .form-hero{background:linear-gradient(110deg,rgba(18,33,66,.9),rgba(18,42,78,.82) 62%,rgba(57,38,91,.78))!important;border-color:rgba(190,211,255,.17)!important;backdrop-filter:blur(22px)}
body[data-theme="dark"] .form-shell{background:rgba(12,23,49,.86)!important;border-color:rgba(190,211,255,.16)!important;backdrop-filter:blur(22px)}
body[data-theme="dark"] .form-intro,body[data-theme="dark"] .form-section{border-color:rgba(190,211,255,.12)!important}
body[data-theme="dark"] .form-intro h2,body[data-theme="dark"] .section-title h3{color:#eef3ff!important}
body[data-theme="dark"] .form-intro p,body[data-theme="dark"] .form-hero p,body[data-theme="dark"] .help,body[data-theme="dark"] .footer-note{color:#9aa9c7!important}
body[data-theme="dark"] .field label,body[data-theme="dark"] .victim label{color:#aab8d4!important}
body[data-theme="dark"] .field input,body[data-theme="dark"] .field select,body[data-theme="dark"] .field textarea,body[data-theme="dark"] .victim input{background:rgba(5,14,33,.84)!important;color:#eef3ff!important;border-color:rgba(190,211,255,.17)!important}
body[data-theme="dark"] .victim{background:rgba(255,255,255,.035)!important;border-color:rgba(190,211,255,.14)!important}
body[data-theme="dark"] .form-footer{background:rgba(4,12,29,.55)!important}
body[data-theme="dark"] .btn-cancel{background:rgba(255,255,255,.08)!important;color:#d2dcf1!important;border-color:rgba(190,211,255,.16)!important}
body[data-theme="dark"] .form-status{background:rgba(255,255,255,.05)!important;border-color:rgba(190,211,255,.16)!important;color:#aebbd8!important}
body[data-theme="dark"] .district-summary-meta{color:#eaf0ff!important}\n            body[data-theme="dark"] .theme-toggle{background:rgba(17,30,59,.78)!important;border-color:rgba(190,211,255,.2)!important;color:#eaf0ff!important}
</style>
</head><body data-theme="light">
                <main class="form-page">
                  <div class="form-top"><a class="back-link" href="/kebencanaan">← Kembali ke dashboard</a><span class="form-status">FORM LAPORAN BARU</span></div>
                  <header class="form-hero"><div class="eyebrow">BPBD · INCIDENT REPORTING</div><h1>Input Kejadian Bencana</h1><p>Lengkapi informasi kejadian, lokasi, dampak, dan dokumentasi lapangan.</p></header>
                  <form class="form-shell" method="post" action="/input-kejadian">
                    <div class="form-intro"><div><h2>Formulir laporan kejadian</h2><p>Kolom bertanda * wajib diisi.</p></div><span class="form-badge">DATA BPBD</span></div>
                    <section class="form-section"><div class="section-title"><span class="step">01</span><h3>Informasi laporan</h3></div><div class="form-grid">
                      <div class="field span2"><label>Jenis bencana *</label><select name="id_jenis_bencana" required>@@OPTIONS_JENIS@@</select></div>
                      <div class="field span2"><label>Pelapor / sumber informasi</label><input name="sumber_info" placeholder="Nama pelapor atau sumber informasi"></div>
                      <div class="field"><label>Tanggal laporan *</label><input type="date" name="tanggal_lapor" value="@@TODAY@@" required></div>
                      <div class="field"><label>Waktu laporan</label><input type="time" name="pukul_lapor" value="@@TIME@@"></div>
                      <div class="field"><label>Tanggal kejadian *</label><input type="date" name="tanggal_kejadian" value="@@TODAY@@" required></div>
                      <div class="field"><label>Waktu kejadian</label><input type="time" name="pukul_kejadian"></div>
                    </div></section>
                    <section class="form-section"><div class="section-title"><span class="step">02</span><h3>Lokasi kejadian</h3></div><div class="form-grid">
                      <div class="field span2"><label>Kecamatan / kelurahan *</label><select name="id_wilayah" required>@@OPTIONS_WILAYAH@@</select></div>
                      <div class="field"><label>RT</label><input name="rt" placeholder="Nomor RT"></div><div class="field"><label>RW</label><input name="rw" placeholder="Nomor RW"></div>
                      <div class="field span4"><label>Alamat / lokasi detail *</label><textarea name="alamat" required placeholder="Nama jalan, dusun, patokan lokasi, atau keterangan alamat"></textarea></div>
                      <div class="field span2"><label>Link Google Maps</label><input type="url" name="maps" placeholder="https://maps.google.com/..."></div>
                      <div class="field span2"><label>Link foto / dokumentasi</label><input type="url" name="link_foto" placeholder="https://..."></div>
                    </div></section>
                    <section class="form-section"><div class="section-title"><span class="step">03</span><h3>Dampak dan korban</h3></div><div class="form-grid">
                      <div class="field"><label>KK terdampak</label><input type="number" name="jumlah_kk" min="0" value="0"></div>
                      <div class="field"><label>Jiwa terdampak</label><input type="number" name="jumlah_jiwa" min="0" value="0"></div>
                      <div class="field"><label>Estimasi kerugian (Rp)</label><input type="number" name="total_kerugian" min="0" step="0.01" value="0"></div>
                      <div class="field"><label>Pemilik / pihak terdampak</label><input name="pemilik_terdampak" placeholder="Warga, fasilitas, dan lainnya"></div>
                      <div class="field span4"><label>Data korban</label><div class="victims">
                        <div class="victim"><label>PS · Selamat</label><input type="number" name="korban_ps" min="0" value="0"></div>
                        <div class="victim"><label>MD · Meninggal</label><input type="number" name="korban_md" min="0" value="0"></div>
                        <div class="victim"><label>LB · Luka berat</label><input type="number" name="korban_lb" min="0" value="0"></div>
                        <div class="victim"><label>LR · Luka ringan</label><input type="number" name="korban_lr" min="0" value="0"></div>
                      </div><div class="help">Jika data belum diketahui, isi 0 dan perbarui setelah ada laporan lanjutan.</div></div>
                      <div class="field span4"><label>Kronologi / kondisi kejadian</label><textarea name="kronologi" placeholder="Jelaskan kejadian, kondisi lapangan, kebutuhan mendesak, atau tindakan awal"></textarea></div>
                      <div class="field span2"><label>Nomor kontak</label><input name="no_kontak" placeholder="Nomor yang dapat dihubungi"></div>
                    </div></section>
                    <div class="form-footer"><div class="footer-note">Pastikan data kejadian telah diperiksa sebelum disimpan.</div><div class="form-actions"><a class="btn btn-cancel" href="/kebencanaan">Batal</a><button class="btn btn-save" type="submit">Simpan kejadian →</button></div></div>
                  </form>
                </main>
                <script defer src="/js/bpbd-ui.js?v=20261209-3"></script>
                </body></html>
                """;

            return html.replace("@@OPTIONS_JENIS@@", opsiJenis.toString())
                    .replace("@@OPTIONS_WILAYAH@@", opsiWilayah.toString())
                    .replace("@@TODAY@@", today)
                    .replace("@@TIME@@", now.substring(0, 5));
        } catch (Exception e) {
            return "<!doctype html><html lang='id'><meta charset='utf-8'><body style='font:14px Arial;background:#091321;color:white;padding:30px'><h2>Form input tidak dapat dimuat</h2><p>"
                    + escape(e.getMessage()) + "</p><a href='/kebencanaan'>Kembali</a></body></html>";
        }
    }

    // -------------------------------------------------------------------------
    // HELPERS
    // -------------------------------------------------------------------------

    private String jsonRows(List<Map<String, Object>> rows) {
        try { return mapper.writeValueAsString(rows); }
        catch (Exception e) { return "[]"; }
    }

    private String jsonArray(List<Map<String, Object>> rows, String key) {
        List<String> values = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            try {
                values.add(mapper.writeValueAsString(row.get(key)));
            } catch (Exception e) {
                values.add("\"\"");
            }
        }
        return "[" + String.join(",", values) + "]";
    }

    private String jsonNullableNumbers(List<Map<String, Object>> rows, String key) {
        List<String> values = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object value = row.get(key);
            if (value == null) values.add("null");
            else if (value instanceof Number) values.add(value.toString());
            else {
                try { values.add(new java.math.BigDecimal(value.toString()).toPlainString()); }
                catch (NumberFormatException e) { values.add("null"); }
            }
        }
        return "[" + String.join(",", values) + "]";
    }

    private String jsonNumbers(List<Map<String, Object>> rows, String key) {
        List<String> values = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object value = row.get(key);
            if (value == null) {
                values.add("0");
            } else if (value instanceof Number) {
                values.add(value.toString());
            } else {
                try {
                    values.add(new java.math.BigDecimal(value.toString()).toPlainString());
                } catch (NumberFormatException e) {
                    values.add("0");
                }
            }
        }
        return "[" + String.join(",", values) + "]";
    }

    private String number(Object value) {
        if (value == null) return "0";
        try {
            return String.format(Locale.forLanguageTag("id-ID"), "%,d",
                    ((Number) value).longValue());
        } catch (Exception e) {
            return "0";
        }
    }

    private String rupiahCompact(Object value) {
        if (value == null) return "Rp 0";
        double amount;
        try {
            amount = ((Number) value).doubleValue();
        } catch (Exception e) {
            return "Rp 0";
        }
        if (amount >= 1_000_000_000_000d) return "Rp " + compact(amount / 1_000_000_000_000d) + " T";
        if (amount >= 1_000_000_000d) return "Rp " + compact(amount / 1_000_000_000d) + " M";
        if (amount >= 1_000_000d) return "Rp " + compact(amount / 1_000_000d) + " jt";
        if (amount >= 1_000d) return "Rp " + compact(amount / 1_000d) + " rb";
        return "Rp " + number(Math.round(amount));
    }

    private String compact(double value) {
        return String.format(Locale.US, "%.1f", value).replace(".0", "").replace('.', ',');
    }

    private String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
