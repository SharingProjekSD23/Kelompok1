package id.bpbd;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Time;
import java.time.LocalDate;
import java.util.*;

/**
 * Modul validasi terpisah untuk:
 * - Kejadian bencana
 * - Logistik masuk
 * - Logistik keluar
 *
 * Status Ditolak tidak menghapus record secara otomatis.
 * Validator harus memilih checkbox "Hapus record" setelah memilih Ditolak.
 * Sebelum hard-delete, snapshot JSONB disimpan ke bidang2.validasi_audit.
 */
@Controller
public class ValidasiController {
    private final JdbcTemplate jdbc;

    private static final Set<String> VALID_STATUS =
            Set.of("Menunggu", "Disetujui", "Ditolak");

    public ValidasiController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/validasi")
    @ResponseBody
    public String index(
            @RequestParam(defaultValue = "7d") String range,
            @RequestParam(defaultValue = "2026") int year,
            @RequestParam(defaultValue = "") String kecamatan,
            @RequestParam(defaultValue = "") String jenisBencana,
            @RequestParam(defaultValue = "") String barangMasuk,
            @RequestParam(defaultValue = "") String sumberMasuk,
            @RequestParam(defaultValue = "") String statusMasuk,
            @RequestParam(defaultValue = "") String barangKeluar,
            @RequestParam(defaultValue = "") String jenisKeluar,
            @RequestParam(defaultValue = "") String kelurahanKeluar,
            @RequestParam(defaultValue = "") String statusKeluar,
            @RequestParam(defaultValue = "") String statusBencana,
            @RequestParam(defaultValue = "1") int pageBencana,
            @RequestParam(defaultValue = "1") int pageMasuk,
            @RequestParam(defaultValue = "1") int pageKeluar) {

        DateRange dates = resolveRange(range, year);
        kecamatan = safe(kecamatan);
        jenisBencana = safe(jenisBencana);
        barangMasuk = safe(barangMasuk);
        sumberMasuk = safe(sumberMasuk);
        statusMasuk = safe(statusMasuk);
        barangKeluar = safe(barangKeluar);
        jenisKeluar = safe(jenisKeluar);
        kelurahanKeluar = safe(kelurahanKeluar);
        statusKeluar = safe(statusKeluar);
        statusBencana = safe(statusBencana);

        try {
            TableResult bencana = loadBencana(dates, kecamatan, jenisBencana, statusBencana, pageBencana);
            TableResult masuk = loadMasuk(dates, barangMasuk, sumberMasuk, statusMasuk, pageMasuk);
            TableResult keluar = loadKeluar(dates, kecamatan, jenisKeluar, kelurahanKeluar,
                    barangKeluar, statusKeluar, pageKeluar);

            List<String> kecamatanOptions = jdbc.queryForList("""
                SELECT DISTINCT kecamatan FROM master.wilayah
                WHERE kecamatan IS NOT NULL AND BTRIM(kecamatan) <> ''
                ORDER BY kecamatan
                """, String.class);
            List<String> kelurahanOptions = jdbc.queryForList("""
                SELECT DISTINCT kelurahan FROM master.wilayah
                WHERE kelurahan IS NOT NULL AND BTRIM(kelurahan) <> ''
                ORDER BY kelurahan
                """, String.class);
            List<Map<String,Object>> jenisOptions = jdbc.queryForList(
                "SELECT id_jenis_bencana AS id, nama_bencana AS nama FROM master.jenis_bencana ORDER BY nama_bencana");
            List<Map<String,Object>> barangOptions = jdbc.queryForList(
                "SELECT id_barang AS id, nama_barang AS nama FROM master.barang ORDER BY nama_barang");
            List<Map<String,Object>> sumberOptions = jdbc.queryForList(
                "SELECT id_sumber AS id, nama_sumber AS nama FROM master.sumber ORDER BY nama_sumber");

            long pending = bencana.pending + masuk.pending + keluar.pending;
            long approved = bencana.approved + masuk.approved + keluar.approved;
            long rejected = bencana.rejected + masuk.rejected + keluar.rejected;

            StringBuilder h = new StringBuilder(30000);
            h.append("<main class='validation-main'>");
            h.append("""
                <header class="validation-header">
                  <div class="validation-heading">
                    <span class="validation-eyebrow">BPBD COMMAND CENTER · QUALITY CONTROL</span>
                    <h1>Validasi Data & Laporan</h1>
                    <p>Pemeriksaan kejadian bencana, logistik masuk, dan logistik keluar dalam satu pusat kerja.</p>
                  </div>
                  <form class="validation-filters" method="get" action="/validasi">
                    <label class="filter-field"><span>Periode data</span><select name="range" onchange="this.form.submit()">
                """);
            h.append(rangeOption("today", "Hari ini", range));
            h.append(rangeOption("7d", "7 hari terakhir", range));
            h.append(rangeOption("1m", "1 bulan terakhir", range));
            h.append(rangeOption("3m", "3 bulan terakhir", range));
            h.append(rangeOption("6m", "6 bulan terakhir", range));
            h.append(rangeOption("1y", "1 tahun terakhir", range));
            h.append(rangeOption("year", "Pilih tahun", range));
            h.append("</select></label><label class='filter-field year-field' " + ("year".equals(range) ? "" : "hidden") + "><span>Tahun</span><select name='year'>");
            int currentYear = LocalDate.now().getYear();
            for (int y=currentYear; y>=currentYear-10; y--) h.append(option(String.valueOf(y), String.valueOf(y), String.valueOf(year)));
            h.append("</select></label><label class='filter-field'><span>Kecamatan</span><select name='kecamatan'><option value=''>Semua kecamatan</option>");
            for (String k : kecamatanOptions) h.append(option(k,k,kecamatan));
            h.append("</select></label><button class='filter-submit' type='submit'>Terapkan</button></form></header>");

            h.append("<div class='validation-range-note'>Periode: ").append(esc(dates.start.toString()))
             .append(" s.d. ").append(esc(dates.end.minusDays(1).toString()))
             .append(" · Setiap tabel menampilkan 10 baris per halaman.</div>");
            h.append("<section class='validation-stats'>")
             .append(stat("Menunggu", pending, "pending"))
             .append(stat("Disetujui", approved, "approved"))
             .append(stat("Ditolak", rejected, "rejected"))
             .append("</section>");

            h.append(renderBencanaPanel(bencana, dates, kecamatan, jenisBencana, statusBencana, jenisOptions, pageBencana));
            h.append(renderMasukPanel(masuk, dates, kecamatan, barangMasuk, sumberMasuk, statusMasuk, barangOptions, sumberOptions, pageMasuk));
            h.append(renderKeluarPanel(keluar, dates, kecamatan, jenisKeluar, kelurahanKeluar, barangKeluar, statusKeluar,
                    jenisOptions, kelurahanOptions, barangOptions, pageKeluar));
            h.append("</main>");
            h.append(validationScripts());
            return page(h.toString());
        } catch (Exception ex) {
            return page("<main class='validation-main'><section class='validation-error'><h1>Validasi Data</h1><p>Halaman validasi gagal dimuat.</p><code>" + esc(ex.getMessage()) + "</code></section></main>");
        }
    }

    private TableResult loadBencana(DateRange d, String kec, String jenis, String status, int pageNo) {
        StringBuilder where = new StringBuilder(" WHERE k.tanggal_lapor >= ? AND k.tanggal_lapor < ? ");
        List<Object> args = new ArrayList<>(List.of(Date.valueOf(d.start), Date.valueOf(d.end)));
        addEquals(where,args,"w.kecamatan",kec);
        addEquals(where,args,"k.id_jenis_bencana",jenis);
        addEquals(where,args,"k.status_approval",status);
        String from = " FROM bidang2.kejadian_bencana k LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana=k.id_jenis_bencana LEFT JOIN master.wilayah w ON w.id_wilayah=k.id_wilayah ";
        return pageQuery("""
            SELECT k.id_bencana::text AS id_data, k.tanggal_lapor,
                   k.tanggal_kejadian, j.nama_bencana, w.kecamatan, w.kelurahan,
                   k.jumlah_kk, k.jumlah_jiwa, k.total_kerugian,
                   k.status_approval
            """ + from, where.toString(), args, "k.tanggal_lapor DESC, k.id_bencana DESC", pageNo);
    }

    private TableResult loadMasuk(DateRange d, String barang, String sumber, String status, int pageNo) {
        StringBuilder where = new StringBuilder(" WHERE v.tanggal >= ? AND v.tanggal < ? ");
        List<Object> args = new ArrayList<>(List.of(Date.valueOf(d.start), Date.valueOf(d.end)));
        addEquals(where,args,"v.id_barang",barang);
        addEquals(where,args,"v.id_sumber",sumber);
        addEquals(where,args,"v.status_approval",status);
        return pageQuery("""
            SELECT v.id_baris_masuk::text AS id_data, v.id_transaksi_masuk,
                   v.tanggal, v.nama_barang, v.nama_sumber, v.jumlah,
                   v.keterangan, v.status_approval
            FROM bidang2.v_rujukan_logistik_masuk v
            """, where.toString(), args, "v.tanggal DESC, v.id_baris_masuk DESC", pageNo);
    }

    private TableResult loadKeluar(DateRange d, String kec, String jenis, String kelurahan,
                                   String barang, String status, int pageNo) {
        StringBuilder where = new StringBuilder(" WHERE v.tanggal_transaksi >= ? AND v.tanggal_transaksi < ? ");
        List<Object> args = new ArrayList<>(List.of(Date.valueOf(d.start), Date.valueOf(d.end)));
        addEquals(where,args,"v.kecamatan",kec);
        addEquals(where,args,"v.id_jenis_bencana",jenis);
        addEquals(where,args,"v.kelurahan",kelurahan);
        addEquals(where,args,"v.id_barang",barang);
        addEquals(where,args,"v.status_approval",status);
        return pageQuery("""
            SELECT v.id_baris_keluar::text AS id_data, v.id_transaksi_keluar,
                   v.tanggal_transaksi, v.tanggal_kejadian, v.nama_bencana,
                   v.kecamatan, v.kelurahan, v.nama_barang, v.jumlah,
                   v.keterangan, v.status_approval
            FROM bidang2.v_rujukan_logistik_keluar v
            """, where.toString(), args, "v.tanggal_transaksi DESC, v.id_baris_keluar DESC", pageNo);
    }

    private TableResult pageQuery(String selectFrom, String where, List<Object> args, String order, int pageNo) {
        Long total = jdbc.queryForObject("SELECT COUNT(*) " + fromPart(selectFrom) + where, Long.class, args.toArray());
        long count = total == null ? 0 : total;
        int pages = Math.max(1, (int)Math.ceil(count / 10.0));
        int safePage = Math.max(1, Math.min(pageNo, pages));
        List<Object> pagedArgs = new ArrayList<>(args);
        pagedArgs.add(10);
        pagedArgs.add((safePage - 1) * 10);
        List<Map<String,Object>> rows = jdbc.queryForList(selectFrom + where + " ORDER BY " + order + " LIMIT ? OFFSET ?", pagedArgs.toArray());
        List<Map<String,Object>> allForStats = jdbc.queryForList("SELECT COALESCE(status_approval,'Menunggu') AS status_approval, COUNT(*) AS jumlah "
                + fromPart(selectFrom) + where + " GROUP BY status_approval", args.toArray());
        long pending=0, approved=0, rejected=0;
        for (Map<String,Object> r:allForStats) {
            String st=String.valueOf(r.get("status_approval")); long n=((Number)r.get("jumlah")).longValue();
            if ("Disetujui".equalsIgnoreCase(st)) approved+=n;
            else if ("Ditolak".equalsIgnoreCase(st)) rejected+=n;
            else pending+=n;
        }
        return new TableResult(rows,count,safePage,pages,pending,approved,rejected);
    }

    private String fromPart(String selectFrom) {
        // Text block Java dapat membuat FROM tepat setelah newline.
        // Karena itu, jangan mencari literal " FROM " yang terlalu kaku.
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?i)\\bFROM\\b")
                .matcher(selectFrom);

        if (!matcher.find()) {
            throw new IllegalArgumentException(
                    "Query tabel tidak memiliki klausa FROM: " + selectFrom);
        }

        return selectFrom.substring(matcher.start());
    }

    private void addEquals(StringBuilder where, List<Object> args, String column, String value) {
        if (value != null && !value.isBlank()) { where.append(" AND ").append(column).append(" = ? "); args.add(value); }
    }

    private String renderBencanaPanel(TableResult r, DateRange d, String kec, String jenis, String status,
                                      List<Map<String,Object>> jenisOptions, int pageNo) {
        StringBuilder h = new StringBuilder();
        h.append(panelStart("bencana","01","Kejadian Bencana","Laporan kejadian bencana terbaru."));
        h.append("<form class='table-filters' method='get' action='/validasi'>").append(hidden("range",d.key)).append(hidden("year",String.valueOf(d.year)))
         .append(hidden("kecamatan",kec)).append("<label>Jenis bencana<select name='jenisBencana'><option value=''>Semua jenis</option>");
        for(Map<String,Object> o:jenisOptions) h.append(option(str(o,"id"),str(o,"nama"),jenis));
        h.append("</select></label><label>Status<select name='statusBencana'>").append(statusOptions(status)).append("</select></label>")
         .append(hidden("pageMasuk","1")).append(hidden("pageKeluar","1")).append("<button class='filter-submit'>Filter tabel</button></form>");
        h.append(renderTable(r,"bencana",List.of("tanggal_lapor","tanggal_kejadian","nama_bencana","kecamatan","kelurahan","jumlah_jiwa","total_kerugian","status_approval"),d,kec,jenis,"", "",status,"",pageNo));
        h.append("</section>"); return h.toString();
    }

    private String renderMasukPanel(TableResult r, DateRange d, String kecamatan, String barang, String sumber, String status,
                                    List<Map<String,Object>> barangOptions, List<Map<String,Object>> sumberOptions, int pageNo) {
        StringBuilder h = new StringBuilder();
        h.append(panelStart("masuk","02","Logistik Masuk","Penerimaan barang dari sumber bantuan atau pengadaan."));
        h.append("<form class='table-filters' method='get' action='/validasi'>").append(hidden("range",d.key)).append(hidden("year",String.valueOf(d.year))).append(hidden("kecamatan",kecamatan))
         .append("<label>Nama barang<select name='barangMasuk'><option value=''>Semua barang</option>");
        for(Map<String,Object> o:barangOptions) h.append(option(str(o,"id"),str(o,"nama"),barang));
        h.append("</select></label><label>Sumber logistik<select name='sumberMasuk'><option value=''>Semua sumber</option>");
        for(Map<String,Object> o:sumberOptions) h.append(option(str(o,"id"),str(o,"nama"),sumber));
        h.append("</select></label><label>Status<select name='statusMasuk'>").append(statusOptions(status)).append("</select></label>")
         .append(hidden("pageBencana","1")).append(hidden("pageKeluar","1")).append("<button class='filter-submit'>Filter tabel</button></form>");
        h.append("<p class='table-hint'>Filter kecamatan tidak diterapkan pada logistik masuk karena transaksi penerimaan tidak memiliki relasi kecamatan kejadian.</p>");
        h.append(renderTable(r,"masuk",List.of("tanggal","nama_barang","nama_sumber","jumlah","keterangan","status_approval"),d,"", "",barang,sumber,status,"",pageNo));
        h.append("</section>"); return h.toString();
    }

    private String renderKeluarPanel(TableResult r, DateRange d, String kec, String jenis, String kelurahan,
                                     String barang, String status, List<Map<String,Object>> jenisOptions,
                                     List<String> kelOptions, List<Map<String,Object>> barangOptions, int pageNo) {
        StringBuilder h = new StringBuilder();
        h.append(panelStart("keluar","03","Logistik Keluar","Penyaluran barang yang terhubung dengan kejadian bencana."));
        h.append("<form class='table-filters' method='get' action='/validasi'>").append(hidden("range",d.key)).append(hidden("year",String.valueOf(d.year)))
         .append(hidden("kecamatan",kec)).append("<label>Jenis bencana<select name='jenisKeluar'><option value=''>Semua jenis</option>");
        for(Map<String,Object> o:jenisOptions) h.append(option(str(o,"id"),str(o,"nama"),jenis));
        h.append("</select></label><label>Kelurahan<select name='kelurahanKeluar'><option value=''>Semua kelurahan</option>");
        for(String k:kelOptions) h.append(option(k,k,kelurahan));
        h.append("</select></label><label>Nama barang<select name='barangKeluar'><option value=''>Semua barang</option>");
        for(Map<String,Object> o:barangOptions) h.append(option(str(o,"id"),str(o,"nama"),barang));
        h.append("</select></label><label>Status<select name='statusKeluar'>").append(statusOptions(status)).append("</select></label>")
         .append(hidden("pageBencana","1")).append(hidden("pageMasuk","1")).append("<button class='filter-submit'>Filter tabel</button></form>");
        h.append(renderTable(r,"keluar",List.of("tanggal_transaksi","tanggal_kejadian","nama_bencana","kecamatan","kelurahan","nama_barang","jumlah","status_approval"),d,kec,jenis,barang,"",status,kelurahan,pageNo));
        h.append("</section>"); return h.toString();
    }

    private String panelStart(String id, String number, String title, String subtitle) {
        return "<section class='validation-list panel table-panel' id='panel-"+id+"'><div class='validation-list-heading'><div><span class='table-index'>"+number+" / DATASET</span><h2>"+title+"</h2><p>"+subtitle+"</p></div><span class='validation-count'>10 baris per halaman</span></div>";
    }

    private String renderTable(TableResult r, String type, List<String> defaults, DateRange d,
                               String kec, String jenis, String barang, String sumber, String status,
                               String kelurahan, int pageNo) {
        StringBuilder h=new StringBuilder();
        h.append("<div class='report-tools'><details class='report-columns'><summary>Atur kolom laporan <span>⌄</span></summary><div class='report-column-list'>");
        LinkedHashMap<String,String> fields=reportFields(type);
        for(String f:fields.keySet()) h.append("<label><input type='checkbox' class='col-toggle' data-table='"+type+"' value='"+f+"' "+(defaults.contains(f)?"checked":"")+"><span>"+fields.get(f)+"</span></label>");
        h.append("</div></details><div class='export-actions'><button type='button' class='secondary-btn' onclick=\"exportValidation('"+type+"','csv')\">Export CSV</button><button type='button' class='primary-btn' onclick=\"exportValidation('"+type+"','xlsx')\">Export XLSX</button></div></div>");
        h.append("<div class='table-meta'>Menampilkan ").append(r.rows.size()).append(" dari ").append(r.total).append(" data · Halaman ").append(r.page).append(" / ").append(r.pages).append("</div>");
        if(r.rows.isEmpty()) h.append("<div class='validation-empty'><strong>Tidak ada data pada periode/filter ini.</strong><span>Perluas rentang tanggal atau ubah filter.</span></div>");
        else {
            h.append("<div class='validation-table-wrap'><table class='validation-table' id='table-").append(type).append("'><thead><tr>");
            for(String f:defaults) h.append("<th data-col='"+f+"'>"+fields.getOrDefault(f,labelField(f))+"</th>");
            h.append("<th>Aksi validasi</th></tr></thead><tbody>");
            for(Map<String,Object> row:r.rows) {
                String id=str(row,"id_data"), statusNow=str(row,"status_approval");
                h.append("<tr>");
                for(String f:defaults) h.append("<td data-col='"+f+"'>").append(esc(displayValue(row.get(f)))).append("</td>");
                String jenisData=type.equals("bencana")?"Bencana":type.equals("masuk")?"Logistik Masuk":"Logistik Keluar";
                h.append("<td><div class='row-actions'><a class='edit-link' href='/validasi/edit?jenis=").append(url(jenisData)).append("&id=").append(url(id)).append("'>Edit</a>")
                 .append("<form method='post' action='/validasi/status' class='status-form' onsubmit='return confirmStatusAction(this)'>")
                 .append(hidden("jenis",jenisData)).append(hidden("id",id)).append("<select name='status' onchange='toggleDeleteChoice(this)'>");
                for(String st:List.of("Menunggu","Disetujui","Ditolak")) h.append(option(st,st,statusNow));
                h.append("</select><label class='delete-choice' hidden><input type='checkbox' name='hapusRecord' value='true'> Hapus record</label><button type='submit'>Simpan</button></form></div></td></tr>");
            }
            h.append("</tbody></table></div>");
        }
        h.append("<nav class='table-pagination'><span>Total ").append(r.total).append(" data</span><div>");
        h.append(pageLink(type,Math.max(1,r.page-1),r.page>1,d,kec,jenis,barang,sumber,status,kelurahan,"‹"));
        h.append("<b>Halaman ").append(r.page).append(" dari ").append(r.pages).append("</b>");
        h.append(pageLink(type,Math.min(r.pages,r.page+1),r.page<r.pages,d,kec,jenis,barang,sumber,status,kelurahan,"›"));
        h.append("</div></nav>");
        h.append("<script type='application/json' id='export-params-").append(type).append("'>").append(exportParams(type,d,kec,jenis,barang,sumber,status,kelurahan)).append("</script>");
        h.append(renderTableReportNote());
        return h.toString();
    }

    private String pageLink(String type,int page,boolean enabled,DateRange d,String kec,String jenis,String barang,String sumber,String status,String kelurahan,String symbol) {
        if(!enabled) return "<span class='page-disabled'>"+(page==1?"‹":"›")+"</span>";
        String pageName=type.equals("bencana")?"pageBencana":type.equals("masuk")?"pageMasuk":"pageKeluar";
        StringBuilder q=new StringBuilder("/validasi?range=").append(url(d.key)).append("&year=").append(d.year).append("&kecamatan=").append(url(kec));
        if(type.equals("bencana")) q.append("&jenisBencana=").append(url(jenis)).append("&statusBencana=").append(url(status));
        if(type.equals("masuk")) q.append("&barangMasuk=").append(url(barang)).append("&sumberMasuk=").append(url(sumber)).append("&statusMasuk=").append(url(status));
        if(type.equals("keluar")) q.append("&jenisKeluar=").append(url(jenis)).append("&barangKeluar=").append(url(barang)).append("&statusKeluar=").append(url(status)).append("&kelurahanKeluar=").append(url(kelurahan));
        q.append("&").append(pageName).append("=").append(page);
        return "<a class='page-button' href='"+q+"'>"+symbol+"</a>";
    }

    private String exportParams(String type,DateRange d,String kec,String jenis,String barang,String sumber,String status,String kelurahan) {
        StringBuilder q=new StringBuilder("type=").append(url(type)).append("&range=").append(url(d.key)).append("&year=").append(d.year);
        q.append("&kecamatan=").append(url(kec)).append("&jenis=").append(url(jenis)).append("&barang=").append(url(barang)).append("&sumber=").append(url(sumber)).append("&status=").append(url(status)).append("&kelurahan=").append(url(kelurahan));
        return q.toString();
    }

    @GetMapping(value="/validasi/export-data", produces="application/json")
    @ResponseBody
    public List<Map<String,Object>> exportData(@RequestParam String type,@RequestParam(defaultValue="7d") String range,
            @RequestParam(defaultValue="2026") int year,@RequestParam(defaultValue="") String kecamatan,
            @RequestParam(defaultValue="") String jenis,@RequestParam(defaultValue="") String barang,
            @RequestParam(defaultValue="") String sumber,@RequestParam(defaultValue="") String status,
            @RequestParam(defaultValue="") String kelurahan,@RequestParam(required=false) List<String> columns) {
        DateRange d=resolveRange(range,year);
        StringBuilder where; List<Object> args=new ArrayList<>(List.of(Date.valueOf(d.start),Date.valueOf(d.end)));
        String select; String from; String dateCol;
        if("bencana".equals(type)) {
            select="SELECT k.id_bencana AS id_bencana,k.tanggal_lapor AS tanggal_lapor,k.tanggal_kejadian,j.nama_bencana,w.kecamatan,w.kelurahan,k.jumlah_kk,k.jumlah_jiwa,k.total_kerugian,k.kronologi,k.korban_ps,k.korban_md,k.korban_lb,k.korban_lr,k.status_approval";
            from=" FROM bidang2.kejadian_bencana k LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana=k.id_jenis_bencana LEFT JOIN master.wilayah w ON w.id_wilayah=k.id_wilayah "; dateCol="k.tanggal_lapor";
        } else if("masuk".equals(type)) {
            select="SELECT v.id_baris_masuk,v.id_transaksi_masuk,v.tanggal,v.nama_barang,v.nama_sumber,v.jumlah,v.keterangan,v.status_approval";
            from=" FROM bidang2.v_rujukan_logistik_masuk v "; dateCol="v.tanggal";
        } else if("keluar".equals(type)) {
            select="SELECT v.id_baris_keluar,v.id_transaksi_keluar,v.tanggal_transaksi,v.tanggal_kejadian,v.nama_bencana,v.kecamatan,v.kelurahan,v.nama_barang,v.jumlah,v.keterangan,v.status_approval";
            from=" FROM bidang2.v_rujukan_logistik_keluar v "; dateCol="v.tanggal_transaksi";
        } else throw new IllegalArgumentException("Jenis laporan tidak valid.");
        where=new StringBuilder(" WHERE "+dateCol+" >= ? AND "+dateCol+" < ? ");
        if("bencana".equals(type)) { addEquals(where,args,"w.kecamatan",kecamatan); addEquals(where,args,"k.id_jenis_bencana",jenis); addEquals(where,args,"k.status_approval",status); }
        if("masuk".equals(type)) { addEquals(where,args,"v.id_barang",barang); addEquals(where,args,"v.id_sumber",sumber); addEquals(where,args,"v.status_approval",status); }
        if("keluar".equals(type)) { addEquals(where,args,"v.kecamatan",kecamatan); addEquals(where,args,"v.id_jenis_bencana",jenis); addEquals(where,args,"v.id_barang",barang); addEquals(where,args,"v.kelurahan",kelurahan); addEquals(where,args,"v.status_approval",status); }
        List<Map<String,Object>> rows=jdbc.queryForList(select+from+where+" ORDER BY "+dateCol+" DESC",args.toArray());
        if(columns==null||columns.isEmpty()) return rows;
        Set<String> allowed=reportFields(type).keySet();
        List<String> safeColumns=columns.stream().filter(allowed::contains).toList();
        if(safeColumns.isEmpty()) return rows;
        List<Map<String,Object>> projected=new ArrayList<>();
        for(Map<String,Object> row:rows){Map<String,Object> item=new LinkedHashMap<>();for(String c:safeColumns)if(row.containsKey(c))item.put(c,row.get(c));projected.add(item);}
        return projected;
    }

    private LinkedHashMap<String,String> reportFields(String type) {
        LinkedHashMap<String,String> m=new LinkedHashMap<>();
        if("bencana".equals(type)) {
            m.put("tanggal_lapor","Tanggal Lapor");m.put("tanggal_kejadian","Tanggal Kejadian");m.put("nama_bencana","Jenis Bencana");m.put("kecamatan","Kecamatan");m.put("kelurahan","Kelurahan");m.put("jumlah_kk","Jumlah KK");m.put("jumlah_jiwa","Jumlah Jiwa");m.put("total_kerugian","Total Kerugian");m.put("kronologi","Kronologi");m.put("korban_ps","Korban PS");m.put("korban_md","Korban MD");m.put("korban_lb","Korban LB");m.put("korban_lr","Korban LR");m.put("status_approval","Status Approval");
        } else if("masuk".equals(type)) {
            m.put("tanggal","Tanggal Penerimaan");m.put("nama_sumber","Sumber Logistik");m.put("nama_barang","Nama Barang");m.put("jumlah","Jumlah Barang");m.put("keterangan","Keterangan");m.put("status_approval","Status Approval");
        } else {
            m.put("tanggal_transaksi","Tanggal Transaksi");m.put("tanggal_kejadian","Tanggal Kejadian");m.put("nama_bencana","Jenis Bencana");m.put("kecamatan","Kecamatan");m.put("kelurahan","Kelurahan");m.put("nama_barang","Nama Barang");m.put("jumlah","Jumlah Barang");m.put("keterangan","Keterangan");m.put("status_approval","Status Approval");
        }
        return m;
    }

    private String validationScripts() {
        return """
        <script src='https://cdn.jsdelivr.net/npm/xlsx@0.18.5/dist/xlsx.full.min.js'></script>
        <script>
        document.querySelectorAll('.status-form select').forEach(toggleDeleteChoice);
        function toggleDeleteChoice(select){const label=select.form.querySelector('.delete-choice');if(!label)return;label.hidden=select.value!=='Ditolak';if(label.hidden)label.querySelector('input').checked=false;}
        function confirmStatusAction(form){const st=form.querySelector('[name=status]').value;const del=form.querySelector('[name=hapusRecord]').checked;if(st==='Ditolak'&&del)return confirm('Record akan dihapus dari tabel utama setelah snapshot disimpan ke audit. Lanjutkan?');if(st==='Ditolak')return confirm('Tolak data tanpa menghapus record?');return confirm('Ubah status menjadi '+st+'?');}
        function toggleYearField(){const range=document.querySelector('[name=range]');const year=document.querySelector('.year-field');if(range&&year)year.hidden=range.value!=='year';}
        document.querySelector('[name=range]')?.addEventListener('change',toggleYearField);toggleYearField();
        async function exportValidation(type,format){const p=document.getElementById('export-params-'+type);if(!p)return;const checked=[...document.querySelectorAll('.col-toggle[data-table="'+type+'"]:checked')].map(x=>x.value);if(!checked.length){alert('Pilih minimal satu kolom laporan.');return;}const qs=new URLSearchParams(p.textContent.trim());checked.forEach(c=>qs.append('columns',c));try{const response=await fetch('/validasi/export-data?'+qs.toString());if(!response.ok)throw new Error('Gagal mengambil data laporan');const data=await response.json();if(!data.length){alert('Tidak ada data untuk diekspor.');return;}const labels={tanggal_lapor:'Tanggal Lapor',tanggal_kejadian:'Tanggal Kejadian',nama_bencana:'Jenis Bencana',kecamatan:'Kecamatan',kelurahan:'Kelurahan',jumlah_kk:'Jumlah KK',jumlah_jiwa:'Jumlah Jiwa',total_kerugian:'Total Kerugian',kronologi:'Kronologi',korban_ps:'Korban PS',korban_md:'Korban MD',korban_lb:'Korban LB',korban_lr:'Korban LR',tanggal:'Tanggal Penerimaan',nama_sumber:'Sumber Logistik',nama_barang:'Nama Barang',jumlah:'Jumlah Barang',keterangan:'Keterangan',status_approval:'Status Approval',tanggal_transaksi:'Tanggal Transaksi'};const rows=data.map(row=>{const out={};checked.forEach(c=>out[labels[c]||c]=row[c]??'');return out;});if(format==='xlsx'){if(!window.XLSX)throw new Error('Library Excel belum tersedia.');const ws=XLSX.utils.json_to_sheet(rows);const wb=XLSX.utils.book_new();XLSX.utils.book_append_sheet(wb,ws,'Laporan');XLSX.writeFile(wb,'laporan_'+type+'.xlsx');}else{const keys=Object.keys(rows[0]);const csv=[keys,...rows.map(r=>keys.map(k=>r[k]))].map(row=>row.map(v=>'"'+String(v??'').replaceAll('"','""')+'"').join(',')).join('\\n');const blob=new Blob(['\\ufeff'+csv],{type:'text/csv;charset=utf-8;'});const a=document.createElement('a'),u=URL.createObjectURL(blob);a.href=u;a.download='laporan_'+type+'.csv';a.click();URL.revokeObjectURL(u);}}catch(e){alert(e.message);}}
        document.querySelectorAll('.col-toggle').forEach(ch=>ch.addEventListener('change',()=>{const table=document.getElementById('table-'+ch.dataset.table);if(!table)return;table.querySelectorAll('[data-col="'+ch.value+'"]').forEach(el=>el.classList.toggle('column-hidden',!ch.checked));}));
        </script>
        """;
    }

    private DateRange resolveRange(String range,int year) {
        LocalDate today=LocalDate.now(); LocalDate start; LocalDate end=today.plusDays(1); String key=range;
        switch(range) {
            case "today" -> start=today;
            case "1m" -> start=today.minusMonths(1).plusDays(1);
            case "3m" -> start=today.minusMonths(3).plusDays(1);
            case "6m" -> start=today.minusMonths(6).plusDays(1);
            case "1y" -> start=today.minusYears(1).plusDays(1);
            case "year" -> { int safeYear=Math.max(2000,Math.min(2100,year)); start=LocalDate.of(safeYear,1,1); end=start.plusYears(1); year=safeYear; }
            default -> { key="7d"; start=today.minusDays(6); }
        }
        return new DateRange(key,start,end,year);
    }

    private String rangeOption(String value,String label,String selected) {
        return "<option value='"+value+"'"+(value.equals(selected)?" selected":"")+">"+label+"</option>";
    }
    private String statusOptions(String selected) {
        return "<option value=''"+(selected.isBlank()?" selected":"")+">Semua status</option>"
             + option("Menunggu","Menunggu",selected)+option("Disetujui","Disetujui",selected)+option("Ditolak","Ditolak",selected);
    }
    private String labelField(String key) {
        return switch (key) {
            case "tanggal_lapor" -> "Tanggal Lapor";
            case "tanggal_kejadian" -> "Tanggal Kejadian";
            case "tanggal_transaksi" -> "Tanggal Transaksi";
            case "tanggal" -> "Tanggal Penerimaan";
            case "nama_bencana" -> "Jenis Bencana";
            case "nama_barang" -> "Nama Barang";
            case "nama_sumber" -> "Sumber Logistik";
            case "jumlah_kk" -> "Jumlah KK";
            case "jumlah_jiwa" -> "Jumlah Jiwa";
            case "total_kerugian" -> "Total Kerugian";
            case "status_approval" -> "Status Approval";
            default -> key.replace('_', ' ').toUpperCase(Locale.ROOT);
        };
    }

    private String displayValue(Object value) { return value==null?"—":String.valueOf(value); }
    private String safe(String value) { return value==null?"":value.trim(); }
    private record DateRange(String key,LocalDate start,LocalDate end,int year) {}
    private record TableResult(List<Map<String,Object>> rows,long total,int page,int pages,long pending,long approved,long rejected) {}

    private String renderTableReportNote() {
        return "<p class='validation-footnote'>Ekspor mengikuti seluruh hasil filter, bukan hanya 10 baris yang sedang terlihat. Status Disetujui, Menunggu, dan Ditolak tetap dapat dipilih untuk kebutuhan pemeriksaan; dashboard operasional tetap hanya memakai data Disetujui.</p>";
    }

    @PostMapping("/validasi/status")
    @ResponseBody
    @Transactional
    public String updateStatus(
            @RequestParam String jenis,
            @RequestParam String id,
            @RequestParam String status,
            @RequestParam(defaultValue = "false") boolean hapusRecord,
            @RequestParam(defaultValue = "") String alasan) {

        if (!VALID_STATUS.contains(status)) return redirectMessage("Status tidak dikenal.");
        if (hapusRecord && !"Ditolak".equals(status)) {
            return redirectMessage("Penghapusan hanya dapat dipilih ketika status Ditolak.");
        }

        try {
            Target target = target(jenis);
            String keyValue = id;

            if ("Logistik Keluar".equals(jenis) && "Disetujui".equals(status)) {
                Integer linkedApproved = jdbc.queryForObject("""
                    SELECT COUNT(*)
                    FROM bidang2.logistik_keluar lk
                    JOIN bidang2.kejadian_bencana k ON k.id_bencana = lk.id_bencana
                    WHERE lk.id_baris_keluar = ?
                      AND k.status_approval = 'Disetujui'
                    """, Integer.class, Long.parseLong(keyValue));
                if (linkedApproved == null || linkedApproved == 0) {
                    return redirectMessage("Transaksi logistik keluar belum dapat disetujui karena kejadian bencana yang dirujuk belum berstatus Disetujui.");
                }
            }

            if (hapusRecord) {
                int audited = auditSnapshot(target, keyValue, "DITOLAK_DAN_DIHAPUS", "Ditolak", alasan);
                if (audited == 0) return redirectMessage("Data tidak ditemukan; tidak ada record yang dihapus.");

                int deleted = jdbc.update(
                    "DELETE FROM " + target.table + " WHERE " + target.pk + " = ?",
                    target.numericKey ? Long.parseLong(keyValue) : keyValue
                );
                if (deleted == 0) throw new IllegalStateException("Record gagal dihapus.");
                return redirectMessage("Data ditolak dan dihapus dari tabel utama. Snapshot tersimpan di bidang2.validasi_audit.");
            }

            int audited = auditSnapshot(target, keyValue, "STATUS_DIUBAH", status, alasan);
            if (audited == 0) return redirectMessage("Data tidak ditemukan.");

            int updated = jdbc.update(
                "UPDATE " + target.table + " SET status_approval=? WHERE " + target.pk + "=?",
                status,
                target.numericKey ? Long.parseLong(keyValue) : keyValue
            );
            if (updated == 0) throw new IllegalStateException("Status tidak berhasil diperbarui.");
            return redirectMessage("Status " + jenis + " berhasil diubah menjadi " + status + ".");
        } catch (Exception ex) {
            return redirectMessage("Gagal memproses validasi: " + ex.getMessage());
        }
    }

    private int auditSnapshot(Target t, String id, String aksi, String statusBaru, String alasan) {
        String key = t.numericKey ? "CAST(? AS BIGINT)" : "?";
        String sql = """
            INSERT INTO bidang2.validasi_audit
                (jenis_data, id_record, aksi, status_baru, alasan, snapshot_data)
            SELECT ?, CAST(t.%s AS TEXT), ?, ?, ?, to_jsonb(t)
            FROM %s t
            WHERE t.%s = %s
            """.formatted(t.pk, t.table, t.pk, key);
        Object keyParam = t.numericKey ? Long.parseLong(id) : id;
        return jdbc.update(sql, t.label, aksi, statusBaru, alasan, keyParam);
    }

    @GetMapping("/validasi/edit")
    @ResponseBody
    public String editForm(@RequestParam String jenis, @RequestParam String id) {
        try {
            StringBuilder h = new StringBuilder();
            h.append("<main class='validation-main'><section class='validation-header edit-header'><div class='validation-heading'><span class='validation-eyebrow'>KOREKSI DATA</span><h1>Edit Data Validasi</h1><p>Form terisi otomatis dari data tersimpan. Ubah hanya bagian yang salah.</p></div><a class='back-link' href='/validasi'>← Kembali ke validasi</a></section>");

            if ("Bencana".equals(jenis)) {
                Map<String, Object> r = jdbc.queryForMap("SELECT * FROM bidang2.kejadian_bencana WHERE id_bencana=?", id);
                h.append("<section class='panel edit-panel'><form method='post' action='/validasi/edit' class='edit-form'>")
                 .append(hidden("jenis", jenis)).append(hidden("id", id))
                 .append(field("Tanggal laporan", "tanggal_lapor", dateValue(r.get("tanggal_lapor")), "date", true))
                 .append(field("Waktu laporan", "pukul_lapor", timeValue(r.get("pukul_lapor")), "time", false))
                 .append(field("Tanggal kejadian", "tanggal_kejadian", dateValue(r.get("tanggal_kejadian")), "date", true))
                 .append(field("Waktu kejadian", "pukul_kejadian", timeValue(r.get("pukul_kejadian")), "time", false))
                 .append("<label>Jenis bencana<select name='id_jenis_bencana' required>").append(masterOptions("SELECT id_jenis_bencana AS id, nama_bencana AS nama FROM master.jenis_bencana ORDER BY nama_bencana", str(r,"id_jenis_bencana"))).append("</select></label>")
                 .append("<label>Wilayah<select name='id_wilayah' required>").append(masterOptions("SELECT id_wilayah AS id, CONCAT(kecamatan,' - ',kelurahan) AS nama FROM master.wilayah ORDER BY kecamatan,kelurahan", str(r,"id_wilayah"))).append("</select></label>")
                 .append(field("Alamat", "alamat", str(r.get("alamat")), "text", true))
                 .append(field("RT", "rt", str(r.get("rt")), "text", false))
                 .append(field("RW", "rw", str(r.get("rw")), "text", false))
                 .append(field("Pemilik terdampak", "pemilik_terdampak", str(r.get("pemilik_terdampak")), "text", false))
                 .append(field("Jumlah KK", "jumlah_kk", str(r.get("jumlah_kk")), "number", false))
                 .append(field("Jumlah jiwa", "jumlah_jiwa", str(r.get("jumlah_jiwa")), "number", false))
                 .append(field("Total kerugian", "total_kerugian", str(r.get("total_kerugian")), "number", false))
                 .append(field("Korban PS", "korban_ps", str(r.get("korban_ps")), "number", false))
                 .append(field("Korban MD", "korban_md", str(r.get("korban_md")), "number", false))
                 .append(field("Korban LB", "korban_lb", str(r.get("korban_lb")), "number", false))
                 .append(field("Korban LR", "korban_lr", str(r.get("korban_lr")), "number", false))
                 .append(field("Sumber informasi", "sumber_info", str(r.get("sumber_info")), "text", false))
                 .append(field("Nomor kontak", "no_kontak", str(r.get("no_kontak")), "text", false))
                 .append(field("Link Maps", "maps", str(r.get("maps")), "url", false))
                 .append(field("Link foto", "link_foto", str(r.get("link_foto")), "url", false))
                 .append("<label class='wide'>Kronologi<textarea name='kronologi'>").append(esc(str(r.get("kronologi")))).append("</textarea></label>")
                 .append(editActions()).append("</form></section>");
            } else if ("Logistik Masuk".equals(jenis) || "Logistik Keluar".equals(jenis)) {
                boolean masuk = "Logistik Masuk".equals(jenis);
                Map<String, Object> r = masuk
                        ? jdbc.queryForMap("SELECT * FROM bidang2.logistik_masuk WHERE id_baris_masuk=?", Long.parseLong(id))
                        : jdbc.queryForMap("SELECT * FROM bidang2.logistik_keluar WHERE id_baris_keluar=?", Long.parseLong(id));
                h.append("<section class='panel edit-panel'><form method='post' action='/validasi/edit' class='edit-form'>")
                 .append(hidden("jenis", jenis)).append(hidden("id", id))
                 .append(field("Tanggal transaksi", masuk ? "tanggal" : "tanggal_transaksi", dateValue(r.get(masuk ? "tanggal" : "tanggal_transaksi")), "date", true))
                 .append("<label>Barang<select name='id_barang' required>").append(masterOptions("SELECT id_barang AS id,nama_barang AS nama FROM master.barang ORDER BY nama_barang", str(r,"id_barang"))).append("</select></label>")
                 .append(field("Jumlah", "jumlah", str(r.get("jumlah")), "number", true));
                if (masuk) {
                    h.append("<label>Sumber logistik<select name='id_sumber' required>").append(masterOptions("SELECT id_sumber AS id,nama_sumber AS nama FROM master.sumber ORDER BY nama_sumber", str(r,"id_sumber"))).append("</select></label>");
                } else {
                    h.append("<label>Kejadian bencana<select name='id_bencana' required>").append(masterOptions("SELECT k.id_bencana AS id, CONCAT(j.nama_bencana,' · ',w.kecamatan,' / ',w.kelurahan) AS nama FROM bidang2.kejadian_bencana k LEFT JOIN master.jenis_bencana j ON j.id_jenis_bencana=k.id_jenis_bencana LEFT JOIN master.wilayah w ON w.id_wilayah=k.id_wilayah WHERE COALESCE(k.status_approval,'Menunggu')='Disetujui' ORDER BY k.tanggal_kejadian DESC", str(r,"id_bencana"))).append("</select></label>");
                }
                h.append("<label class='wide'>Keterangan<textarea name='keterangan'>").append(esc(str(r.get("keterangan")))).append("</textarea></label>").append(editActions()).append("</form></section>");
            } else {
                return page("<main class='validation-main'><div class='validation-error'>Jenis data tidak dikenal.</div></main>");
            }
            h.append("</main>");
            return page(h.toString());
        } catch (EmptyResultDataAccessException ex) {
            return page("<main class='validation-main'><div class='validation-error'>Data tidak ditemukan.</div></main>");
        } catch (Exception ex) {
            return page("<main class='validation-main'><div class='validation-error'>Gagal membuka data: " + esc(ex.getMessage()) + "</div></main>");
        }
    }

    @PostMapping("/validasi/edit")
    @ResponseBody
    @Transactional
    public String saveEdit(
            @RequestParam String jenis,
            @RequestParam String id,
            @RequestParam(required = false) String tanggal_lapor,
            @RequestParam(required = false) String pukul_lapor,
            @RequestParam(required = false) String tanggal_kejadian,
            @RequestParam(required = false) String pukul_kejadian,
            @RequestParam(required = false) String id_jenis_bencana,
            @RequestParam(required = false) String id_wilayah,
            @RequestParam(required = false) String alamat,
            @RequestParam(required = false) String rt,
            @RequestParam(required = false) String rw,
            @RequestParam(required = false) String pemilik_terdampak,
            @RequestParam(required = false, defaultValue = "0") int jumlah_kk,
            @RequestParam(required = false, defaultValue = "0") int jumlah_jiwa,
            @RequestParam(required = false, defaultValue = "0") BigDecimal total_kerugian,
            @RequestParam(required = false, defaultValue = "") String kronologi,
            @RequestParam(required = false, defaultValue = "0") int korban_ps,
            @RequestParam(required = false, defaultValue = "0") int korban_md,
            @RequestParam(required = false, defaultValue = "0") int korban_lb,
            @RequestParam(required = false, defaultValue = "0") int korban_lr,
            @RequestParam(required = false, defaultValue = "") String sumber_info,
            @RequestParam(required = false, defaultValue = "") String no_kontak,
            @RequestParam(required = false, defaultValue = "") String maps,
            @RequestParam(required = false, defaultValue = "") String link_foto,
            @RequestParam(required = false) String tanggal,
            @RequestParam(required = false) String tanggal_transaksi,
            @RequestParam(required = false) String id_barang,
            @RequestParam(required = false) String id_sumber,
            @RequestParam(required = false) String id_bencana,
            @RequestParam(required = false) BigDecimal jumlah,
            @RequestParam(required = false, defaultValue = "") String keterangan) {
        try {
            int updated;
            if ("Bencana".equals(jenis)) {
                if (tanggal_lapor == null || tanggal_kejadian == null || id_jenis_bencana == null || id_wilayah == null) {
                    throw new IllegalArgumentException("Tanggal, jenis bencana, dan wilayah wajib diisi.");
                }
                updated = jdbc.update("""
                    UPDATE bidang2.kejadian_bencana SET
                      tanggal_lapor=?, pukul_lapor=?, tanggal_kejadian=?, pukul_kejadian=?,
                      id_jenis_bencana=?, id_wilayah=?, alamat=?, rt=?, rw=?, pemilik_terdampak=?,
                      jumlah_kk=?, jumlah_jiwa=?, total_kerugian=?, kronologi=?, korban_ps=?,
                      korban_md=?, korban_lb=?, korban_lr=?, sumber_info=?, no_kontak=?, maps=?,
                      link_foto=?, status_approval='Menunggu'
                    WHERE id_bencana=?
                    """, Date.valueOf(tanggal_lapor), timeOrDefault(pukul_lapor), Date.valueOf(tanggal_kejadian),
                        timeOrDefault(pukul_kejadian), id_jenis_bencana, id_wilayah, nullToEmpty(alamat),
                        nullToEmpty(rt), nullToEmpty(rw), nullToEmpty(pemilik_terdampak), jumlah_kk,
                        jumlah_jiwa, total_kerugian, kronologi, korban_ps, korban_md, korban_lb, korban_lr,
                        sumber_info, no_kontak, maps, link_foto, id);
            } else if ("Logistik Masuk".equals(jenis)) {
                if (tanggal == null || id_barang == null || id_sumber == null || jumlah == null || jumlah.signum() <= 0) {
                    throw new IllegalArgumentException("Tanggal, barang, sumber, dan jumlah wajib diisi dengan benar.");
                }
                updated = jdbc.update("""
                    UPDATE bidang2.logistik_masuk SET tanggal=?, id_barang=?, id_sumber=?, jumlah=?,
                      keterangan=?, status_approval='Menunggu'
                    WHERE id_baris_masuk=?
                    """, Date.valueOf(tanggal), id_barang, id_sumber, jumlah, keterangan, Long.parseLong(id));
            } else if ("Logistik Keluar".equals(jenis)) {
                if (tanggal_transaksi == null || id_barang == null || id_bencana == null || jumlah == null || jumlah.signum() <= 0) {
                    throw new IllegalArgumentException("Tanggal, barang, kejadian, dan jumlah wajib diisi dengan benar.");
                }
                updated = jdbc.update("""
                    UPDATE bidang2.logistik_keluar SET tanggal_transaksi=?, id_barang=?, id_bencana=?, jumlah=?,
                      keterangan=?, status_approval='Menunggu'
                    WHERE id_baris_keluar=?
                    """, Date.valueOf(tanggal_transaksi), id_barang, id_bencana, jumlah, keterangan, Long.parseLong(id));
            } else {
                throw new IllegalArgumentException("Jenis data tidak dikenal.");
            }
            if (updated == 0) return redirectMessage("Data tidak ditemukan.");
            return redirectMessage("Data berhasil diperbarui dan status dikembalikan menjadi Menunggu untuk validasi ulang.");
        } catch (Exception ex) {
            return page("<main class='validation-main'><div class='validation-error'>Gagal menyimpan perubahan: " + esc(ex.getMessage()) + "</div><p><a href='/validasi'>Kembali</a></p></main>");
        }
    }

    private Target target(String jenis) {
        return switch (jenis) {
            case "Bencana" -> new Target("Bencana", "bidang2.kejadian_bencana", "id_bencana", false);
            case "Logistik Masuk" -> new Target("Logistik Masuk", "bidang2.logistik_masuk", "id_baris_masuk", true);
            case "Logistik Keluar" -> new Target("Logistik Keluar", "bidang2.logistik_keluar", "id_baris_keluar", true);
            default -> throw new IllegalArgumentException("Jenis data tidak dikenal.");
        };
    }

    private record Target(String label, String table, String pk, boolean numericKey) {}

    /** Menghitung jumlah baris berdasarkan status approval pada data yang sedang ditampilkan. */
    private long countStatus(List<Map<String, Object>> rows, String status) {
        return rows.stream()
                .filter(row -> status.equalsIgnoreCase(str(row, "status_approval")))
                .count();
    }

    private String page(String content) {
        return """
            <!doctype html><html lang="id"><head>
            <meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Validasi Data · BPBD Command Center</title>
            <link rel="preconnect" href="https://fonts.googleapis.com"><link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
            <link href="https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700;800&display=swap" rel="stylesheet">
            <style>
            :root{font-family:Inter,system-ui,sans-serif;color:#24364d;background:#f3f6fa;font-synthesis:none}
            *{box-sizing:border-box}body{margin:0;min-height:100vh;background:radial-gradient(circle at 90% 0%,rgba(245,153,103,.12),transparent 28%),#f3f6fa;color:#24364d}
            .validation-main{width:min(100% - 44px,1500px);margin:0 auto;padding:24px 0 40px}
            .validation-header{display:flex;align-items:center;justify-content:space-between;gap:22px;padding:20px 22px;margin-bottom:15px;border:1px solid #dce5ef;border-radius:17px;background:rgba(255,255,255,.82);box-shadow:0 10px 30px rgba(28,47,70,.055);backdrop-filter:blur(18px)}
            .validation-heading{min-width:220px;max-width:520px}.validation-eyebrow{font-size:9px;font-weight:800;letter-spacing:1.4px;color:#e16c3b}.validation-heading h1{margin:5px 0 4px;font-size:clamp(22px,2vw,29px);line-height:1.2;letter-spacing:-.8px;color:#20344d}.validation-heading p{margin:0;color:#78879a;font-size:11px;line-height:1.55}
            .validation-filters{display:flex;align-items:end;justify-content:flex-end;gap:8px;flex:1;min-width:0}.filter-field{display:grid;gap:5px;min-width:125px}.filter-field span{font-size:9px;font-weight:800;color:#718198}.filter-field select{width:100%;height:36px;padding:0 10px;border:1px solid #dbe3ed;border-radius:9px;background:#fff;color:#334960;font:600 10px Inter, sans-serif}.filter-submit{height:36px;padding:0 14px;border:0;border-radius:9px;background:linear-gradient(135deg,#f18b58,#dc603a);color:#fff;font:800 10px Inter,sans-serif;cursor:pointer;white-space:nowrap}
            .validation-range-note{margin:0 2px 11px;color:#8290a2;font-size:10px}
            .validation-stats{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:10px;margin-bottom:13px}.validation-stat{display:flex;align-items:center;gap:11px;padding:12px 14px;border:1px solid #e0e7ef;border-radius:12px;background:#fff;box-shadow:0 5px 18px rgba(28,47,70,.035)}.stat-icon{width:32px;height:32px;display:grid;place-items:center;border-radius:10px;font-size:15px;font-weight:900}.validation-stat small{display:block;color:#7b899b;font-size:9px;font-weight:700}.validation-stat strong{display:block;color:#263b54;font-size:20px;line-height:1.2}.pending .stat-icon{background:#fff3dc;color:#a96a0c}.approved .stat-icon{background:#e5f7ef;color:#16815a}.rejected .stat-icon{background:#ffebe9;color:#bd4943}
            .panel{padding:15px 16px;border:1px solid #dfe6ee;border-radius:14px;background:rgba(255,255,255,.88);box-shadow:0 9px 26px rgba(28,47,70,.045)}.validation-list-heading{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:12px}.validation-list-heading h2{margin:0;color:#263b54;font-size:14px}.validation-list-heading p{margin:4px 0 0;color:#8290a2;font-size:10px}.validation-count{padding:5px 9px;border-radius:99px;background:#f1f4f8;color:#64758b;font-size:9px;font-weight:800}
            .validation-table-wrap{width:100%;overflow-x:auto;border:1px solid #e3e9f0;border-radius:10px}table{width:100%;min-width:980px;border-collapse:separate;border-spacing:0;background:#fff;font-size:10px}th{padding:10px 11px;text-align:left;background:#f3f6fa;color:#718198;font-size:8px;letter-spacing:.65px;text-transform:uppercase;font-weight:900;white-space:nowrap}td{padding:10px 11px;border-top:1px solid #edf1f5;color:#52657b;vertical-align:middle;white-space:nowrap}tbody tr:hover{background:#fafcff}td strong{display:block;color:#2b4058;font-size:10px}td small{display:block;margin-top:3px;color:#96a2b1;font-size:8px}.date-cell{font-variant-numeric:tabular-nums}.amount-cell{font-weight:800;color:#334960;font-variant-numeric:tabular-nums}
            .kind-chip,.status-badge{display:inline-flex;align-items:center;padding:5px 8px;border-radius:99px;font-size:8px;font-weight:850;white-space:nowrap}.kind-disaster{background:#fff0e8;color:#bd542d}.kind-in{background:#e8f7ef;color:#18764f}.kind-out{background:#eaf1ff;color:#4168b6}.status-pending{background:#fff3dc;color:#98600b}.status-approved{background:#e5f7ef;color:#16784f}.status-rejected{background:#ffebe9;color:#b43e38}
            .row-actions{display:flex;align-items:center;gap:6px}.edit-link{padding:7px 9px;border:1px solid #dce4ed;border-radius:7px;color:#536b85;text-decoration:none;font-size:9px;font-weight:800}.status-form{display:flex;align-items:center;gap:5px;margin:0}.status-form select{width:105px;height:29px;margin:0;padding:0 6px;border:1px solid #dce4ed;border-radius:7px;background:#fff;color:#40556c;font-size:9px}.status-form button{height:29px;padding:0 9px;border:0;border-radius:7px;background:#263f61;color:white;font-size:9px;font-weight:800;cursor:pointer}
            .delete-choice{display:inline-flex;align-items:center;gap:4px;font-size:9px;font-weight:700;color:#b43e38;white-space:nowrap}.delete-choice[hidden]{display:none}.delete-choice input{width:13px;height:13px;margin:0;accent-color:#c74740}
            .validation-empty{display:grid;gap:5px;place-items:center;padding:45px 15px;color:#65778d;text-align:center}.validation-empty strong{font-size:12px}.validation-empty span{font-size:10px;color:#93a0ae}.validation-footnote{margin:11px 2px 0;color:#8794a4;font-size:9px;line-height:1.55}.validation-error{padding:18px;border:1px solid #f0c9c5;border-radius:12px;background:#fff4f2;color:#9b3931;font-size:12px}
            .edit-header{margin-bottom:14px}.back-link{padding:8px 11px;border:1px solid #dce4ed;border-radius:8px;color:#52677e;text-decoration:none;font-size:10px;font-weight:800;white-space:nowrap}.edit-panel{max-width:1000px;margin:0 auto}.edit-form{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:11px 14px}.edit-form label{display:grid;gap:5px;color:#65778c;font-size:9px;font-weight:800}.edit-form input,.edit-form select,.edit-form textarea{width:100%;min-width:0;height:36px;padding:8px 10px;border:1px solid #dbe3ed;border-radius:8px;background:#fff;color:#334960;font:500 10px Inter,sans-serif}.edit-form textarea{height:75px;resize:vertical}.edit-form .wide{grid-column:1/-1}.edit-actions{grid-column:1/-1;display:flex;justify-content:flex-end;gap:8px;padding-top:8px}.edit-actions a,.edit-actions button{padding:9px 13px;border-radius:8px;font-size:10px;font-weight:800;text-decoration:none}.edit-actions a{border:1px solid #dce4ed;color:#536b85}.edit-actions button{border:0;background:#e16c3b;color:#fff;cursor:pointer}
            body[data-theme='dark']{background:radial-gradient(circle at 90% 0%,rgba(72,99,183,.16),transparent 30%),#071226;color:#e8efff}
            body[data-theme='dark'] .validation-header,body[data-theme='dark'] .panel,body[data-theme='dark'] .validation-stat{background:rgba(13,27,54,.92);border-color:rgba(174,196,238,.16);box-shadow:0 10px 28px rgba(0,0,0,.18)}
            body[data-theme='dark'] .validation-heading h1,body[data-theme='dark'] .validation-list-heading h2,body[data-theme='dark'] td strong,body[data-theme='dark'] .validation-stat strong{color:#edf3ff}
            body[data-theme='dark'] .validation-heading p,body[data-theme='dark'] .validation-list-heading p,body[data-theme='dark'] .validation-stat small,body[data-theme='dark'] .validation-range-note,body[data-theme='dark'] .validation-footnote{color:#9caccb}
            body[data-theme='dark'] .filter-field span{color:#aebcda}body[data-theme='dark'] .filter-field select,body[data-theme='dark'] .status-form select,body[data-theme='dark'] .edit-form input,body[data-theme='dark'] .edit-form select,body[data-theme='dark'] .edit-form textarea{background:#091832;border-color:rgba(177,198,237,.2);color:#eaf0ff;color-scheme:dark}
            body[data-theme='dark'] .validation-table-wrap{border-color:rgba(177,198,237,.16)}body[data-theme='dark'] table{background:#0b1933}body[data-theme='dark'] th{background:#172b50;color:#c4d1ed}body[data-theme='dark'] td{border-color:rgba(177,198,237,.1);color:#bac8e3}body[data-theme='dark'] tbody tr:hover{background:rgba(93,119,181,.09)}body[data-theme='dark'] .amount-cell{color:#e0e9ff}
            body[data-theme='dark'] .edit-link,body[data-theme='dark'] .back-link,body[data-theme='dark'] .edit-actions a{border-color:rgba(177,198,237,.2);color:#c5d2ed}body[data-theme='dark'] .validation-count{background:rgba(255,255,255,.08);color:#c4d1ed}
            body[data-theme='dark'] .status-pending{background:rgba(201,137,42,.18);color:#ffd68b}body[data-theme='dark'] .status-approved{background:rgba(30,145,101,.18);color:#83e2b8}body[data-theme='dark'] .status-rejected{background:rgba(200,69,69,.18);color:#ffaaa5}
            body[data-theme='dark'] .delete-choice{color:#ffaaa5}
            @media(max-width:900px){.validation-header{align-items:stretch;flex-direction:column}.validation-filters{justify-content:flex-start;flex-wrap:wrap}.filter-field{flex:1;min-width:135px}}
            @media(max-width:600px){.validation-main{width:calc(100% - 24px);padding:13px 0 30px}.validation-stats{grid-template-columns:1fr}.validation-filters{display:grid;grid-template-columns:1fr 1fr}.filter-submit{grid-column:1/-1}.edit-form{grid-template-columns:1fr}.edit-form .wide,.edit-actions{grid-column:auto}.validation-list-heading{align-items:flex-start;flex-direction:column}}
            .table-panel{margin:0 0 15px}.table-index{display:block;margin-bottom:4px;color:#e16c3b;font-size:8px;font-weight:900;letter-spacing:1.2px}.table-filters{display:flex;align-items:end;gap:9px;flex-wrap:wrap;padding:11px;margin:0 0 11px;border:1px solid #e4eaf1;border-radius:10px;background:rgba(244,247,251,.72)}.table-filters label{display:grid;gap:4px;min-width:145px;color:#718198;font-size:9px;font-weight:800}.table-filters select{height:32px;padding:0 9px;border:1px solid #dbe3ed;border-radius:8px;background:#fff;color:#334960;font:600 10px Inter,sans-serif}.table-hint{margin:0 0 10px;color:#8290a2;font-size:9px}.report-tools{display:flex;justify-content:space-between;align-items:center;gap:10px;margin:0 0 9px}.report-columns{position:relative}.report-columns summary{cursor:pointer;list-style:none;padding:7px 10px;border:1px solid #dce4ed;border-radius:8px;color:#536b85;font-size:9px;font-weight:800}.report-columns summary::-webkit-details-marker{display:none}.report-column-list{position:absolute;z-index:10;top:35px;left:0;width:min(520px,80vw);max-height:260px;overflow:auto;display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:7px;padding:12px;border:1px solid #dce4ed;border-radius:10px;background:#fff;box-shadow:0 12px 30px rgba(20,40,65,.15)}.report-column-list label{display:flex;align-items:center;gap:6px;color:#53677e;font-size:9px}.report-column-list input{accent-color:#e16c3b}.column-hidden{display:none!important}.table-pagination{display:flex;align-items:center;justify-content:space-between;margin-top:11px;color:#8290a2;font-size:9px}.table-pagination>div{display:flex;align-items:center;gap:9px}.table-pagination b{color:#52677e;font-size:9px}.page-button,.page-disabled{display:grid;place-items:center;width:27px;height:27px;border:1px solid #dce4ed;border-radius:7px;color:#536b85;text-decoration:none;font-size:15px}.page-disabled{opacity:.35}.year-field[hidden]{display:none}.validation-filters .year-field{min-width:85px}
            body[data-theme='dark'] .table-filters{background:rgba(7,19,42,.72);border-color:rgba(177,198,237,.15)}body[data-theme='dark'] .table-filters label{color:#aebcda}body[data-theme='dark'] .table-filters select{background:#091832;border-color:rgba(177,198,237,.2);color:#eaf0ff;color-scheme:dark}body[data-theme='dark'] .table-hint{color:#9caccb}body[data-theme='dark'] .report-columns summary,body[data-theme='dark'] .page-button,body[data-theme='dark'] .page-disabled{background:#0b1933;border-color:rgba(177,198,237,.2);color:#c5d2ed}body[data-theme='dark'] .report-column-list{background:#0b1933;border-color:rgba(177,198,237,.2)}body[data-theme='dark'] .report-column-list label,body[data-theme='dark'] .table-pagination b{color:#c5d2ed}
            @media(max-width:650px){.table-filters{align-items:stretch}.table-filters label{flex:1;min-width:130px}.report-tools{align-items:flex-start;flex-direction:column}.table-pagination{align-items:flex-start;gap:8px;flex-direction:column}}
            </style></head><body data-theme="light">""" + content + """
            <script defer src="/js/bpbd-ui.js?v=20261210-approval1"></script>
            </body></html>
            """;
    }

    private String redirectMessage(String message) {
        return page("<main class='validation-main'><section class='validation-header'><div class='validation-heading'><span class='validation-eyebrow'>BPBD COMMAND CENTER</span><h1>Validasi Data</h1><p>" + esc(message) + "</p></div><a class='back-link' href='/validasi'>Kembali ke validasi</a></section></main>");
    }

    private String stat(String label, long value, String type) {
        String icon = switch (type) { case "approved" -> "✓"; case "rejected" -> "×"; default -> "◷"; };
        return "<div class='validation-stat " + type + "'><span class='stat-icon'>" + icon + "</span><div><small>" + esc(label) + "</small><strong>" + value + "</strong></div></div>";
    }

    private String badge(String status) {
        String cls = switch (status) { case "Disetujui" -> "status-approved"; case "Ditolak" -> "status-rejected"; default -> "status-pending"; };
        return "<span class='status-badge " + cls + "'>" + esc(status) + "</span>";
    }

    private String kindClass(String jenis) {
        return switch (jenis) { case "Bencana" -> "kind-disaster"; case "Logistik Masuk" -> "kind-in"; default -> "kind-out"; };
    }

    private String option(String value, String label, String selected) {
        return "<option value='" + esc(value) + "'" + (Objects.equals(value, selected) ? " selected" : "") + ">" + esc(label) + "</option>";
    }

    private String masterOptions(String sql, String selected) {
        List<Map<String, Object>> options = jdbc.queryForList(sql);
        StringBuilder b = new StringBuilder("<option value=''>Pilih...</option>");
        for (Map<String, Object> row : options) b.append(option(str(row,"id"), str(row,"nama"), selected));
        return b.toString();
    }

    private String field(String label, String name, String value, String type, boolean required) {
        return "<label>" + esc(label) + "<input type='" + esc(type) + "' name='" + esc(name) + "' value='" + esc(value) + "' " + (required ? "required" : "") + "></label>";
    }

    private String hidden(String name, String value) {
        return "<input type='hidden' name='" + esc(name) + "' value='" + esc(value) + "'>";
    }

    private String editActions() {
        return "<div class='edit-actions'><a href='/validasi'>Batal</a><button type='submit'>Simpan perubahan</button></div><p class='validation-footnote' style='grid-column:1/-1'>Setelah diedit, status otomatis menjadi Menunggu dan harus divalidasi ulang.</p>";
    }

    private String str(Map<String, Object> row, String key) { return str(row.get(key)); }
    private String str(Object value) { return value == null ? "" : String.valueOf(value); }
    private String blankDash(String value) { return value == null || value.isBlank() ? "—" : value; }
    private String dateValue(Object value) { return value == null ? "" : String.valueOf(value).substring(0, 10); }
    private String timeValue(Object value) { return value == null ? "00:00" : String.valueOf(value).substring(0, 5); }
    private Time timeOrDefault(String value) { return Time.valueOf(value == null || value.isBlank() ? "00:00:00" : (value.length() == 5 ? value + ":00" : value)); }
    private String nullToEmpty(String value) { return value == null ? "" : value; }

    private String url(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private String esc(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
