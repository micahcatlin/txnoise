package screenshots

import java.io.File
import javax.imageio.ImageIO

/** Writes the HTML diff report and summary.json for a set of comparison results. */
object Report {

    fun write(
        reportDir: File,
        results: List<ImageResult>,
        baselineLabel: String,
        candidateLabel: String,
        warnings: List<String>,
    ): File {
        reportDir.deleteRecursively()
        reportDir.mkdirs()

        val rows = results.map { r ->
            val dir = File(reportDir, r.device).apply { mkdirs() }
            val stem = r.name.removeSuffix(".png")
            val golden = r.baseline?.let { copy(it, File(dir, "$stem.golden.png")) }
            val actual = r.candidate?.let { copy(it, File(dir, "$stem.actual.png")) }
            val diff = r.diffImage?.let { img -> File(dir, "$stem.diff.png").also { ImageIO.write(img, "png", it) } }
            Row(r, golden?.rel(reportDir), actual?.rel(reportDir), diff?.rel(reportDir))
        }

        File(reportDir, "summary.json").writeText(summaryJson(results, baselineLabel, candidateLabel))
        return File(reportDir, "index.html").apply { writeText(html(rows, baselineLabel, candidateLabel, warnings)) }
    }

    private class Row(val r: ImageResult, val golden: String?, val actual: String?, val diff: String?)

    private fun copy(src: File, dst: File) = src.copyTo(dst, overwrite = true)
    private fun File.rel(base: File) = relativeTo(base).invariantSeparatorsPath

    private fun summaryJson(results: List<ImageResult>, baseline: String, candidate: String): String {
        val items = results.joinToString(",\n") { r ->
            val area = r.changedArea?.joinToString(",", "[", "]") ?: "null"
            """    {"device": ${q(r.device)}, "name": ${q(r.name)}, "status": ${q(r.status.name)}, """ +
                """"diffRatio": ${r.diffRatio}, "changedArea": $area, "message": ${q(r.message)}}"""
        }
        val failed = results.count { it.status != Status.PASS }
        return "{\n  \"baseline\": ${q(baseline)},\n  \"candidate\": ${q(candidate)},\n" +
            "  \"total\": ${results.size},\n  \"notPassing\": $failed,\n  \"results\": [\n$items\n  ]\n}\n"
    }

    private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun html(rows: List<Row>, baseline: String, candidate: String, warnings: List<String>): String {
        val attention = rows.filter { it.r.status != Status.PASS }
        val passing = rows.filter { it.r.status == Status.PASS }
        val counts = Status.entries.joinToString(" · ") { s -> "${rows.count { it.r.status == s }} ${s.name.lowercase()}" }

        fun section(list: List<Row>, open: Boolean) = list.groupBy { it.r.device }.entries.joinToString("\n") { (device, items) ->
            "<h3>${esc(device)}</h3>\n" + items.joinToString("\n") { card(it, open) }
        }

        return """
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Screenshot Report</title>
<style>
  :root { --bg:#f7f7f8; --fg:#1c1c1e; --muted:#6e6e73; --card:#fff; --line:#d8d8dc;
          --fail:#c62828; --new:#b26a00; --pass:#2e7d32; }
  @media (prefers-color-scheme: dark) {
    :root { --bg:#141416; --fg:#ececf0; --muted:#9a9aa0; --card:#1f1f23; --line:#34343a;
            --fail:#ff6b6b; --new:#ffb74d; --pass:#81c784; }
  }
  body { margin:0; padding:24px 16px 64px; background:var(--bg); color:var(--fg);
         font:14px/1.45 -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; }
  main { max-width:1400px; margin:0 auto; }
  h1 { margin:0 0 4px; font-size:22px; }
  .meta { color:var(--muted); margin-bottom:16px; }
  .warn { border:1px solid var(--new); color:var(--new); padding:8px 12px; border-radius:8px; margin:8px 0; }
  h2 { margin:28px 0 8px; font-size:17px; }
  h3 { margin:18px 0 6px; font-size:14px; color:var(--muted); font-family:ui-monospace, Menlo, monospace; }
  details { background:var(--card); border:1px solid var(--line); border-radius:10px; margin:8px 0; }
  summary { cursor:pointer; padding:10px 14px; display:flex; gap:12px; align-items:baseline; flex-wrap:wrap; }
  .name { font-family:ui-monospace, Menlo, monospace; font-weight:600; }
  .badge { font-size:11px; font-weight:700; letter-spacing:.04em; padding:2px 6px; border-radius:4px; color:#fff; }
  .FAIL { background:var(--fail); } .NEW, .MISSING { background:var(--new); } .PASS { background:var(--pass); }
  .msg { color:var(--muted); }
  .grid { display:grid; grid-template-columns:repeat(auto-fit, minmax(200px, 1fr)); gap:12px; padding:0 14px 14px; }
  figure { margin:0; } figcaption { color:var(--muted); font-size:12px; margin-bottom:4px; }
  img { width:100%; height:auto; display:block; border:1px solid var(--line); border-radius:6px; background:#000; }
  .swipe { position:relative; }
  .swipe .top { position:absolute; inset:0; clip-path:inset(0 0 0 var(--pos, 50%)); }
  .swipe input { width:100%; margin-top:6px; }
  .empty { color:var(--muted); padding:8px 0; }
</style>
</head>
<body>
<main>
  <h1>Screenshot Report</h1>
  <div class="meta">Baseline: <code>${esc(baseline)}</code><br>Candidate: <code>${esc(candidate)}</code><br>$counts</div>
  ${warnings.joinToString("\n") { "<div class=\"warn\">${esc(it)}</div>" }}
  <h2>Needs attention</h2>
  ${if (attention.isEmpty()) "<div class=\"empty\">Nothing. Every screenshot matches its baseline.</div>" else section(attention, open = true)}
  <h2>Passing</h2>
  ${if (passing.isEmpty()) "<div class=\"empty\">None.</div>" else section(passing, open = false)}
</main>
<script>
  document.querySelectorAll('.swipe input').forEach(function (input) {
    input.addEventListener('input', function () { input.parentNode.style.setProperty('--pos', input.value + '%'); });
  });
</script>
</body>
</html>
""".trimStart()
    }

    private fun card(row: Row, open: Boolean): String {
        val r = row.r
        val area = r.changedArea?.let { (x, y, w, h) -> " · changed area ${w}×${h} at ($x, $y)" } ?: ""
        val figures = buildList {
            row.golden?.let { add(fig("Golden", it)) }
            row.actual?.let { add(fig("Actual", it)) }
            row.diff?.let { add(fig("Diff (magenta = changed)", it)) }
            if (row.golden != null && row.actual != null) {
                add(
                    "<figure><figcaption>Swipe: golden ◀ ▶ actual</figcaption><div class=\"swipe\">" +
                        "<img src=\"${esc(row.golden)}\" alt=\"golden\"><img class=\"top\" src=\"${esc(row.actual)}\" alt=\"actual\">" +
                        "<input type=\"range\" min=\"0\" max=\"100\" value=\"50\" aria-label=\"Swipe position\"></div></figure>"
                )
            }
        }.joinToString("")
        return "<details${if (open) " open" else ""}><summary><span class=\"badge ${r.status}\">${r.status}</span>" +
            "<span class=\"name\">${esc(r.name)}</span><span class=\"msg\">${esc(r.message)}$area</span></summary>" +
            "<div class=\"grid\">$figures</div></details>"
    }

    private fun fig(caption: String, src: String) =
        "<figure><figcaption>$caption</figcaption><a href=\"${esc(src)}\"><img src=\"${esc(src)}\" alt=\"${esc(caption)}\" loading=\"lazy\"></a></figure>"
}
