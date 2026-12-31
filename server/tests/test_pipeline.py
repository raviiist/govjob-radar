"""End-to-end tests of the nightly logic with a fake web and a fake AI (no network)."""
import sys
from datetime import date, timedelta
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parents[1]))

from govjob import publish  # noqa: E402
from govjob.http import Fetched  # noqa: E402
from govjob.pipeline import Bundle, Nightly  # noqa: E402
from govjob.store import MemoryStore  # noqa: E402
from govjob.util import parse_date  # noqa: E402

TODAY = date(2026, 11, 26)

SRC = {"id": "isro", "name": "ISRO", "level": "central", "sector": "space_research", "kind": "mixed",
       "home": "https://www.isro.gov.in", "hints": ["https://www.isro.gov.in/OldCareers.html"]}
CFG = {"defaults": {"official_suffixes": [".gov.in", ".nic.in"], "max_new_notices_per_source": 20,
                    "max_age_days": 120}, "sources": [SRC]}

HOME = """<html><body><a href="/About.html">About</a><a href="/Careers.html">Careers</a>
<a href="/Tenders.html">Tenders</a></body></html>"""
CAREERS = """<html><body><table>
<tr><td>Recruitment of Scientist/Engineer SC – Advt No. ISRO:ICRB:01(EMC):2026</td>
<td>20/11/2026</td><td><a href="/docs/advt01.pdf">Advertisement</a></td></tr>
<tr><td>Tender for canteen</td><td><a href="/docs/tender.pdf">Tender notice</a></td></tr>
<tr><td>Result of written test 2024</td><td>01/01/2025</td><td><a href="/docs/old.pdf">Result</a></td></tr>
</table></body></html>"""
ADVT_TEXT = ("INDIAN SPACE RESEARCH ORGANISATION. Advertisement No. ISRO:ICRB:01(EMC):2026. "
             "Recruitment of Scientist/Engineer 'SC' in Level 10 of Pay Matrix. Total 63 posts. "
             "Online applications are invited. Last date for receipt of online application: 15.12.2026. "
             "Age limit 28 years as on 15.12.2026. " + "Details of posts and eligibility. " * 30)
CORR_TEXT = ("ISRO Corrigendum to Advertisement No. ISRO:ICRB:01(EMC):2026. The last date for receipt of "
             "online applications is extended from 15.12.2026 to 31.12.2026. " + "Other conditions remain. " * 30)


class FakeFetcher:
    def __init__(self, pages):
        self.pages = pages
        self.stats = {"requests": 0, "errors": 0, "tls_fallbacks": 0}

    def get(self, url, head_only=False):
        self.stats["requests"] += 1
        v = self.pages.get(url)
        if v is None:
            return Fetched(url=url, status=404, error="HTTP 404", error_code="HTTP_404")
        if isinstance(v, Fetched):
            return v
        ct = "application/pdf" if url.endswith(".pdf") else "text/html"
        return Fetched(url=url, final_url=url, status=200, content_type=ct, content=v.encode())


class FakeAI:
    available = True
    key = "x"
    model = "fake"

    def __init__(self, answers):
        self.answers = answers
        self.calls = 0

    def extract_notice(self, *, text, pdf_bytes, source, url, link_text):
        self.calls += 1
        return self.answers[url]

    def pick_listing(self, source, links):
        return None


AI_ADVT = {"doc_type": "recruitment", "title": "Scientist/Engineer 'SC' – 63 posts", "organisation": "ISRO",
           "advt_no": "ISRO:ICRB:01(EMC):2026", "level": "central", "sector": "space_research",
           "posts": [{"name": "Scientist/Engineer SC", "vacancies": 63, "pay_level": 10}],
           "min_qualification": "engineering", "age_max": 28, "last_date": "2026-12-15",
           "apply_mode": "online", "apply_url": "https://apps.ursc.gov.in/apply",
           "evidence": {"last_date_text": "Last date for receipt of online application: 15.12.2026"},
           "confidence": 0.93}
AI_CORR = {"doc_type": "corrigendum", "title": "Corrigendum", "advt_no": "ISRO:ICRB:01(EMC):2026",
           "corrigendum": {"refers_to_advt_no": "ISRO:ICRB:01(EMC):2026", "new_last_date": "2026-12-31",
                           "old_last_date": "2026-12-15"}, "confidence": 0.9}


def pages(extra=None):
    p = {"https://www.isro.gov.in": HOME, "https://www.isro.gov.in/Careers.html": CAREERS,
         "https://www.isro.gov.in/docs/advt01.pdf": ADVT_TEXT}
    p.update(extra or {})
    return p


def new_store():
    st = MemoryStore()
    st.settings["review_new_sources"] = False
    return st


def run(store, pg, ai, today=TODAY):
    n = Nightly(store, CFG, ai, fetcher=FakeFetcher(pg), today=today)
    real = n._read_document

    def read(url, src, prefer_new=None):
        if url in pg and url.endswith(".pdf"):
            return Bundle(notice_url=url, docs=[url], parts=[pg[url]])
        if url in pg:
            return real(url, src, prefer_new=prefer_new)
        return Bundle(notice_url=url, error="404")
    n._read_document = read
    return n.run()


def test_rediscovers_listing_and_publishes_verified_job():
    st = new_store()
    s = run(st, pages(), FakeAI({"https://www.isro.gov.in/docs/advt01.pdf": AI_ADVT}))
    assert st.sources["isro"]["listing_url"] == "https://www.isro.gov.in/Careers.html"
    jobs = list(st.jobs.values())
    assert len(jobs) == 1 and jobs[0]["status"] == "live", jobs[0]["review_reasons"]
    assert jobs[0]["kind"] == "recruitment" and jobs[0]["pay_level_min"] == 10
    assert s.published == 1


def test_unverifiable_date_goes_to_review():
    st = new_store()
    bad = dict(AI_ADVT, last_date="2026-12-20",
               evidence={"last_date_text": "Last date for receipt of online application: 20.12.2026"})
    run(st, pages(), FakeAI({"https://www.isro.gov.in/docs/advt01.pdf": bad}))
    j = next(iter(st.jobs.values()))
    assert j["status"] == "pending_review"
    assert any("verbatim" in r or "match" in r for r in j["review_reasons"])


def test_new_source_reviewed_first_week():
    st = MemoryStore()  # review_new_sources default True
    run(st, pages(), FakeAI({"https://www.isro.gov.in/docs/advt01.pdf": AI_ADVT}))
    assert next(iter(st.jobs.values()))["status"] == "pending_review"


def test_corrigendum_extends_and_expiry_respects_extension():
    st = new_store()
    ai = FakeAI({"https://www.isro.gov.in/docs/advt01.pdf": AI_ADVT,
                 "https://www.isro.gov.in/docs/corr01.pdf": AI_CORR})
    run(st, pages(), ai)
    # Night after the original last date: a corrigendum appears on the page.
    careers2 = CAREERS.replace("</table>", '<tr><td>Corrigendum: extension of last date Advt No. '
                               'ISRO:ICRB:01(EMC):2026</td><td>14/12/2026</td>'
                               '<td><a href="/docs/corr01.pdf">Corrigendum</a></td></tr></table>')
    pg = pages({"https://www.isro.gov.in/Careers.html": careers2, "https://www.isro.gov.in/docs/corr01.pdf": CORR_TEXT})
    s = run(st, pg, ai, today=date(2026, 12, 16))
    j = next(iter(st.jobs.values()))
    assert j["last_date"] == "2026-12-31" and j["extended"] and j["status"] == "live"
    assert j["extension_history"][0]["from"] == "2026-12-15"
    assert s.extensions == 1


def test_expired_job_waits_then_closes():
    st = new_store()
    ai = FakeAI({"https://www.isro.gov.in/docs/advt01.pdf": AI_ADVT})
    run(st, pages(), ai)
    for i in range(1, 5):
        run(st, pages(), ai, today=date(2026, 12, 15) + timedelta(days=i))
        j = next(iter(st.jobs.values()))
        if i <= 3:
            assert j["status"] == "awaiting_extension_check", (i, j["status"])
    assert j["status"] == "closed"


def test_broken_link_hidden_after_two_nights_and_recovers():
    st = new_store()
    ai = FakeAI({"https://www.isro.gov.in/docs/advt01.pdf": AI_ADVT})
    run(st, pages(), ai)
    broken = pages({"https://www.isro.gov.in/docs/advt01.pdf": None})
    broken = {k: v for k, v in broken.items() if v is not None}
    run(st, broken, ai, today=TODAY + timedelta(days=1))
    run(st, broken, ai, today=TODAY + timedelta(days=2))
    j = next(iter(st.jobs.values()))
    assert j["status"] == "link_broken"
    assert any(e["code"] == "LINK_BROKEN" and not e["resolved"] for e in st.errors.values())
    run(st, pages(), ai, today=TODAY + timedelta(days=3))
    assert next(iter(st.jobs.values()))["status"] == "live"
    assert all(e["resolved"] for e in st.errors.values() if e["code"] == "LINK_BROKEN")


def test_failing_source_flagged_after_three_nights():
    st = new_store()
    for i in range(3):
        run(st, {}, FakeAI({}), today=TODAY + timedelta(days=i))
    errs = [e for e in st.errors.values() if e["code"] == "SOURCE_FAILING"]
    assert errs and not errs[0]["resolved"]
    run(st, pages(), FakeAI({"https://www.isro.gov.in/docs/advt01.pdf": AI_ADVT}), today=TODAY + timedelta(days=3))
    assert all(e["resolved"] for e in st.errors.values() if e["code"] == "SOURCE_FAILING")


def test_quota_stops_ai_and_retries_tomorrow():
    from govjob.ai import QuotaExhausted

    class QuotaAI(FakeAI):
        def extract_notice(self, **kw):
            raise QuotaExhausted("429 per day")
    st = new_store()
    run(st, pages(), QuotaAI({}))
    assert not st.jobs
    assert any(e["code"] == "AI_QUOTA" for e in st.errors.values())
    assert not st.seen.get("isro")   # not marked as seen -> read next night
    run(st, pages(), FakeAI({"https://www.isro.gov.in/docs/advt01.pdf": AI_ADVT}), today=TODAY + timedelta(days=1))
    assert len(st.jobs) == 1


def test_publish_feed_and_shrink_guard():
    st = new_store()
    run(st, pages(), FakeAI({"https://www.isro.gov.in/docs/advt01.pdf": AI_ADVT}))
    feed, meta = publish.build(st.jobs, CFG)
    assert meta["count"] == 1 and not publish.validate(feed)
    assert "review_reasons" not in feed["jobs"][0] and "confidence" not in feed["jobs"][0]
    assert publish.shrink_too_much(100, 30) and not publish.shrink_too_much(100, 80)


def test_off_domain_notice_dropped():
    st = new_store()
    careers = CAREERS.replace('/docs/advt01.pdf', 'https://fake-jobs.example.com/advt01.pdf')
    run(st, pages({"https://www.isro.gov.in/Careers.html": careers}), FakeAI({}))
    assert not st.jobs


def test_indian_dates():
    assert parse_date("15.12.2026") == date(2026, 12, 15)
    assert parse_date("05/01/2027") == date(2027, 1, 5)
    assert parse_date("31st December, 2026") == date(2026, 12, 31)


# ---------------- deputation circular with "within 30 days of issue" + extension on the same page ----
DOS_HOME = """<a href="/Careers.html">Careers</a>"""
DOS_CAREERS = """<table><tr><td>Advt. No. A.26011/1/2025-I dated 15.10.2026: Filling up of Group-A and Group-B
posts in DoS Secretariat on deputation basis</td><td><a href="/DOSRecruitment10.html">View</a></td></tr></table>"""
DOS_PAGE_1 = """<h1>Application for the posts of Group-A and Group-B</h1><p>Advertisement Number: A.26011/1/2025-I</p>
<a href="/pdf/Deputation_advertisement_15102026.pdf">Bilingual Advertisement</a>"""
DOS_PAGE_2 = DOS_PAGE_1 + """<a href="/pdf/Extension_of_last_date_06112026.pdf">Extension: Circular</a>"""
ADVT = ("Government of India, Department of Space. No. A.26011/1/2025-I dated 15.10.2026. Filling up of posts on "
        "deputation basis. Section Officer (2 posts) in Level 8 of the Pay Matrix. Applications should reach within 30 days from the date of issue of this circular. "
        + "Eligibility details. " * 40)
EXT = ("Department of Space. No. A.26011/1/2025-I (Vol.II) dated 06.11.2026. The last date for receipt of "
       "applications is extended up to 30.11.2026. " + "Other terms unchanged. " * 30)
DOS_SRC = {"id": "isro", "name": "ISRO", "level": "central", "sector": "space_research", "kind": "mixed",
           "home": "https://www.isro.gov.in"}
DOS_CFG = {"defaults": CFG["defaults"], "sources": [DOS_SRC]}

AI_DEP = {"doc_type": "deputation", "title": "Group-A and Group-B posts in DoS Secretariat", "organisation": "Department of Space",
          "advt_no": "A.26011/1/2025-I", "level": "central", "sector": "space_research",
          "posts": [{"name": "Section Officer", "vacancies": 2, "pay_level": 8}], "last_date": None,
          "issue_date": "2026-10-15",
          "deadline_rule": {"days": 30, "from": "issue", "from_date": "2026-10-15", "text": "within 30 days from the date of issue"},
          "evidence": {"last_date_text": None}, "confidence": 0.9}
AI_DEP_EXT = dict(AI_DEP, last_date="2026-11-30", extended=True, original_last_date="2026-11-14",
                  extension_doc_url="https://www.isro.gov.in/pdf/Extension_of_last_date_06112026.pdf",
                  evidence={"last_date_text": "is extended up to 30.11.2026"})


class BundleAI(FakeAI):
    """Answers by what the bundle contains."""
    def extract_notice(self, *, text, pdf_bytes, source, url, link_text):
        self.calls += 1
        return AI_DEP_EXT if "extended up to 30.11.2026" in text else AI_DEP


def dos_pages(page):
    return {"https://www.isro.gov.in": DOS_HOME, "https://www.isro.gov.in/Careers.html": DOS_CAREERS,
            "https://www.isro.gov.in/DOSRecruitment10.html": page,
            "https://www.isro.gov.in/pdf/Deputation_advertisement_15102026.pdf": ADVT,
            "https://www.isro.gov.in/pdf/Extension_of_last_date_06112026.pdf": EXT}


class PdfFetcher(FakeFetcher):
    def get(self, url, head_only=False):
        f = super().get(url, head_only)
        if url.endswith(".pdf") and f.ok:
            f.content = b"%PDF-" + f.content     # pretend; pdf_to_text is patched below
        return f


def run_dos(store, page, today, monkeypatch):
    import govjob.pipeline as pl
    monkeypatch.setattr(pl, "pdf_to_text", lambda b: b[5:].decode())
    n = Nightly(store, DOS_CFG, BundleAI({}), fetcher=PdfFetcher(dos_pages(page)), today=today)
    return n.run()


def test_relative_deadline_is_calculated_and_published(monkeypatch):
    st = new_store()
    run_dos(st, DOS_PAGE_1, date(2026, 10, 20), monkeypatch)
    j = next(iter(st.jobs.values()))
    assert j["kind"] == "deputation" and j["last_date"] == "2026-11-14", j
    assert "Calculated" in j["last_date_note"] and j["status"] == "live", j["review_reasons"]
    assert j["detail_url"].endswith("DOSRecruitment10.html")


def test_extension_on_same_page_is_found_later(monkeypatch):
    st = new_store()
    run_dos(st, DOS_PAGE_1, date(2026, 10, 20), monkeypatch)
    run_dos(st, DOS_PAGE_2, date(2026, 11, 7), monkeypatch)      # extension PDF added to the page
    j = next(iter(st.jobs.values()))
    assert j["last_date"] == "2026-11-30" and j["extended"] and j["status"] == "live", j
    assert j["extension_history"][-1]["from"] == "2026-11-14"


def test_first_seen_after_extension_reads_both_documents(monkeypatch):
    # Exactly the reported case: crawler first meets the notice when the extension already exists.
    st = new_store()
    run_dos(st, DOS_PAGE_2, date(2026, 11, 26), monkeypatch)
    j = next(iter(st.jobs.values()))
    assert j["last_date"] == "2026-11-30" and j["extended"] and j["status"] == "live", (j.get("review_reasons"), j)


class FakeRenderer:
    available = True
    error = None

    def __init__(self, pages):
        self.p = pages
        self.pages = 0

    def html(self, url, timeout_ms=0):
        self.pages += 1
        return (url, self.p[url]) if url in self.p else None


def test_javascript_site_is_read_with_browser():
    st = new_store()
    empty = {"https://www.isro.gov.in": "<div id='root'></div>", "https://www.isro.gov.in/docs/advt01.pdf": ADVT_TEXT}
    r = FakeRenderer({"https://www.isro.gov.in": HOME, "https://www.isro.gov.in/Careers.html": CAREERS})
    n = Nightly(st, CFG, FakeAI({"https://www.isro.gov.in/docs/advt01.pdf": AI_ADVT}), fetcher=FakeFetcher(empty),
                today=TODAY, renderer=r)
    n._read_document = lambda url, src: Bundle(notice_url=url, docs=[url], parts=[empty[url]])
    n.run()
    assert len(st.jobs) == 1 and st.sources["isro"].get("needs_js")


def test_only_government_endings_are_trusted():
    from govjob.util import domain_allowed
    suf = [".gov.in", ".nic.in", ".mil.in"]
    home = "https://www.isro.gov.in"
    assert domain_allowed("https://ursc.gov.in/a.pdf", home, [], suf)
    assert not domain_allowed("https://jobs-isro.org.in/a.pdf", home, [], suf)       # anyone can register .org.in
    assert not domain_allowed("https://xyzcollege.ac.in/a.pdf", home, [], suf)       # private colleges use .ac.in
    assert domain_allowed("https://careers.ntpc.co.in/a", "https://careers.ntpc.co.in", ["ntpc.co.in"], suf)
    assert not domain_allowed("https://ntpc-careers.co.in/a", "https://careers.ntpc.co.in", ["ntpc.co.in"], suf)


def test_photo_filter_keeps_only_free_landscape_non_logo():
    from govjob import images

    class R:
        def raise_for_status(self): pass

        def json(self):
            def page(title, lic, w=1600, h=900):
                return {"title": title, "imageinfo": [{"thumburl": f"https://upload.wikimedia.org/{title}", "width": w,
                        "height": h, "descriptionurl": "https://commons.wikimedia.org/wiki/" + title,
                        "extmetadata": {"LicenseShortName": {"value": lic}, "Artist": {"value": "<a>Someone</a>"}}}]}
            return {"query": {"pages": {
                "1": page("File:Train.jpg", "CC BY-SA 4.0"),
                "2": page("File:Railway logo.jpg", "CC BY-SA 4.0"),            # logo -> skipped
                "3": page("File:Station.jpg", "All rights reserved"),          # not free -> skipped
                "4": page("File:Tall.jpg", "CC0", w=900, h=1600),              # portrait -> skipped
                "5": page("File:Parade.jpg", "GODL-India"),
            }}}

    class S:
        def get(self, *a, **k): return R()
    got = images.search(S(), "x")
    assert [g["title"] for g in got] == ["File:Train.jpg", "File:Parade.jpg"]
    assert got[0]["credit"].startswith("Someone · CC BY-SA 4.0")


# ---------------- Dec 2026 fixes: same advert number, late extensions, FAQs, pay levels ----------------
ESIC_LIST = """<table>
<tr><td>Walk-in interview on 16.12.2026 for Contractual Specialists and Senior Residents, ESIC Hospital Kolhapur</td>
<td>05/12/2026</td><td><a href="/docs/kolhapur.pdf">Advertisement No 03/2026</a></td></tr>
<tr><td>Recruitment of Faculty and Senior Residents on contractual basis, ESIC MCH Sanathnagar Hyderabad</td>
<td>23/12/2026</td><td><a href="/docs/hyderabad.pdf">Advertisement No 03/2026</a></td></tr>
<tr><td>FAQs on recruitment of Senior Residents 2026</td><td>20/12/2026</td><td><a href="/docs/faq.pdf">FAQ</a></td></tr>
</table>"""
KOL = ("Advertisement No 03/2026 ESIC Hospital Kolhapur. Walk in interview on 16.12.2026 for Specialist and Senior "
       "Resident. " + "Details. " * 40)
HYD = ("Advertisement No: 03/2026 ESIC Medical College Hospital Sanathnagar Hyderabad. Walk-in Interview "
       "04-01-27 to 08-01-27 for Faculty and Senior Residents. Last interview 08.01.2027. " + "Details. " * 40)
AI_KOL = {"doc_type": "recruitment", "title": "Contractual Specialist and Senior Resident – 22 posts",
          "organisation": "ESIC", "advt_no": "03/2026", "location": "ESIC Hospital, Kolhapur, Maharashtra",
          "posts": [{"name": "Specialist", "vacancies": 8}, {"name": "Senior Resident", "vacancies": 14}],
          "last_date": "2026-12-16", "evidence": {"last_date_text": "Walk in interview on 16.12.2026"},
          "confidence": 0.95}
AI_HYD = {"doc_type": "recruitment", "title": "Faculty and Senior Residents on contractual basis",
          "organisation": "ESIC", "advt_no": "03/2026", "location": "ESIC Medical College Hospital, Sanathnagar, Hyderabad",
          "posts": [{"name": "Professor", "vacancies": 9}, {"name": "Senior Resident", "vacancies": 30}],
          "last_date": "2027-01-08", "evidence": {"last_date_text": "Last interview 08.01.2027"}, "confidence": 0.95}


def test_same_advert_number_from_two_offices_is_two_jobs():
    pg = {"https://www.isro.gov.in": HOME, "https://www.isro.gov.in/Careers.html": ESIC_LIST,
          "https://www.isro.gov.in/docs/kolhapur.pdf": KOL, "https://www.isro.gov.in/docs/hyderabad.pdf": HYD,
          "https://www.isro.gov.in/docs/faq.pdf": "FAQ " * 100}
    ai = FakeAI({"https://www.isro.gov.in/docs/kolhapur.pdf": AI_KOL,
                 "https://www.isro.gov.in/docs/hyderabad.pdf": AI_HYD})
    st = new_store()
    run(st, pg, ai, today=date(2026, 12, 10))
    jobs = list(st.jobs.values())
    assert len(jobs) == 2, [j["title"] for j in jobs]
    assert not any(j.get("pending_extension") for j in jobs)
    assert {j["last_date"] for j in jobs} == {"2026-12-16", "2027-01-08"}
    assert ai.calls == 2                      # the FAQ link was never sent to the AI


def test_old_wrong_extension_is_repaired_and_other_advert_read_again():
    st = new_store()
    from govjob.verify import legacy_job_id
    jid = legacy_job_id("isro", "03/2026", "https://www.isro.gov.in/docs/kolhapur.pdf", "x")
    st.jobs[jid] = {"id": jid, "source_id": "isro", "title": AI_KOL["title"], "advt_no": "03/2026",
                    "location": AI_KOL["location"], "notice_url": "https://www.isro.gov.in/docs/kolhapur.pdf",
                    "last_date": "2026-12-16", "status": "pending_review", "first_seen": "2026-12-06T00:00:00+00:00",
                    "review_reasons": ["Possible date extension to 2027-01-08 (listed again with a later last date, "
                                       "match 100%, date not cross-checked)"],
                    "pending_extension": {"to": "2027-01-08", "notice_url": "https://www.isro.gov.in/docs/hyderabad.pdf"}}
    pg = {"https://www.isro.gov.in": HOME, "https://www.isro.gov.in/Careers.html": ESIC_LIST,
          "https://www.isro.gov.in/docs/kolhapur.pdf": KOL, "https://www.isro.gov.in/docs/hyderabad.pdf": HYD}
    # Both links were already "seen" on the earlier, buggy night.
    from govjob.extract import Link
    st.seen["isro"] = [Link(u, t, "").key for u, t in [("https://www.isro.gov.in/docs/kolhapur.pdf", "Advertisement No 03/2026"),
                                                       ("https://www.isro.gov.in/docs/hyderabad.pdf", "Advertisement No 03/2026")]]
    ai = FakeAI({"https://www.isro.gov.in/docs/kolhapur.pdf": AI_KOL, "https://www.isro.gov.in/docs/hyderabad.pdf": AI_HYD})
    run(st, pg, ai, today=date(2026, 12, 10))
    kol = st.jobs[jid]
    assert not kol.get("pending_extension") and not kol["review_reasons"], kol
    hyd = [j for j in st.jobs.values() if j["id"] != jid]
    assert len(hyd) == 1 and hyd[0]["last_date"] == "2027-01-08"
    assert any(e["code"] == "EXTENSIONS_REPAIRED" for e in st.errors.values())


EXT2 = ("Department of Space. No. A.26011/1/2025-I (Vol.III) dated 16.12.2026. The last date for receipt of "
        "applications is further extended up to 31.01.2027. " + "Other terms unchanged. " * 30)
AI_DEP_EXT2 = dict(AI_DEP, last_date="2027-01-31", extended=True, original_last_date="2026-11-30",
                   extension_doc_url="https://www.isro.gov.in/pdf/Extension_31012027.pdf",
                   evidence={"last_date_text": "further extended up to 31.01.2027"})


class BundleAI2(BundleAI):
    def extract_notice(self, *, text, pdf_bytes, source, url, link_text):
        self.calls += 1
        if "31.01.2027" in text:
            return AI_DEP_EXT2
        return AI_DEP_EXT if "extended up to 30.11.2026" in text else AI_DEP


def run_dos2(store, page, today, monkeypatch, ai=None, extra=None):
    import govjob.pipeline as pl
    monkeypatch.setattr(pl, "pdf_to_text", lambda b: b[5:].decode())
    pg = dos_pages(page)
    pg.update(extra or {})
    n = Nightly(store, DOS_CFG, ai or BundleAI2({}), fetcher=PdfFetcher(pg), today=today)
    return n.run()


def test_late_extension_reopens_a_closed_job(monkeypatch):
    """The reported ISRO case: closed after 30 Nov, then extended to 31 Jan on the same page."""
    st = new_store()
    run_dos2(st, DOS_PAGE_2, date(2026, 11, 26), monkeypatch)
    for d in range(1, 6):
        run_dos2(st, DOS_PAGE_2, date(2026, 11, 30) + timedelta(days=d), monkeypatch)
    j = next(iter(st.jobs.values()))
    assert j["status"] == "closed", j["status"]
    page3 = DOS_PAGE_2 + """<a href="/pdf/Extension_31012027.pdf">Further extension of last date</a>"""
    run_dos2(st, page3, date(2026, 12, 18), monkeypatch,
             extra={"https://www.isro.gov.in/pdf/Extension_31012027.pdf": EXT2})
    j = next(iter(st.jobs.values()))
    assert j["status"] == "live" and j["last_date"] == "2027-01-31", (j["status"], j["last_date"], j.get("review_reasons"))


def test_extension_checked_before_new_notices_when_ai_allowance_is_small(monkeypatch):
    from govjob.ai import QuotaExhausted

    class OneCallAI(BundleAI2):
        def extract_notice(self, **kw):
            if self.calls >= 1:
                raise QuotaExhausted("daily limit")
            return super().extract_notice(**kw)
    st = new_store()
    run_dos2(st, DOS_PAGE_2, date(2026, 11, 26), monkeypatch)
    page3 = DOS_PAGE_2 + """<a href="/pdf/Extension_31012027.pdf">Further extension of last date</a>"""
    careers = DOS_CAREERS.replace("</table>", "".join(
        f'<tr><td>New recruitment notice {i} dated 10.12.2026</td><td><a href="/pdf/new{i}.pdf">Advertisement</a></td></tr>'
        for i in range(5)) + "</table>")
    extra = {"https://www.isro.gov.in/pdf/Extension_31012027.pdf": EXT2, "https://www.isro.gov.in/Careers.html": careers}
    extra.update({f"https://www.isro.gov.in/pdf/new{i}.pdf": "Recruitment. " * 50 for i in range(5)})
    run_dos2(st, page3, date(2026, 11, 28), monkeypatch, ai=OneCallAI({}), extra=extra)
    j = next(j for j in st.jobs.values() if j["kind"] == "deputation")
    assert j["last_date"] == "2027-01-31", j["last_date"]


def test_pay_level_kept_only_if_written_for_the_post():
    from govjob.verify import verify_pay_levels
    job = {"posts": [{"name": "Section Officer", "pay_level": 8, "pay_text": None},
                     {"name": "Assistant", "pay_level": 6, "pay_text": "Level 7 in Pay Matrix"},
                     {"name": "UDC", "pay_level": 5, "pay_text": None}]}
    text = ("Section Officer – Level 8 of Pay Matrix. Assistant – Level 7. Officers holding analogous posts "
            "or with 5 years regular service in Level 6 may apply.")
    reasons = verify_pay_levels(job, text, scanned=False)
    assert [p["pay_level"] for p in job["posts"]] == [8, 7, None]
    assert job["pay_level_min"] == 7 and job["pay_level_max"] == 8 and "UDC" in reasons[0]


def test_generic_advert_numbers():
    from govjob.verify import is_generic_advt
    assert is_generic_advt("03/2026") and is_generic_advt("Advt No. 1/2026-27") and is_generic_advt("Advertisement No: 03/2026")
    assert not is_generic_advt("ISRO:ICRB:01(EMC):2026") and not is_generic_advt("A.26011/1/2025-I")


def test_apply_link_without_https_is_accepted():
    from govjob.verify import build_job
    j = build_job(dict(AI_ADVT, apply_url="www.isro.gov.in/apply"), source=SRC, notice_url="https://www.isro.gov.in/a.pdf",
                  page_url="https://www.isro.gov.in", link_text="x")
    assert j["apply_url"] == "https://www.isro.gov.in/apply"
