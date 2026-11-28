# User manuals

| File | Language | Audience | Covers |
|------|----------|----------|--------|
| `member-guide-en.pdf` | English | **Members** | The complete member guide, as sent on approval |
| `member-guide-nl.pdf` | Nederlands | **Leden** | Idem, in het Nederlands |
| `../../backend/src/main/resources/manual/member-guide-en.md` | English | **Members** | Source text of the guide above |
| `../../backend/src/main/resources/manual/member-guide-nl.md` | Nederlands | **Leden** | Bovenstaande brontekst in het Nederlands |
| `USER-GUIDE.md` / `USER-GUIDE.pdf` | English | Members + admins | Business directory & federation walkthrough (8 screenshots) |
| `GEBRUIKERSHANDLEIDING.md` / `.pdf` | Nederlands | Leden + beheerders | Zelfde walkthrough in het Nederlands |
| `../user-manual-en.html` / `../user-manual-nl.html` | EN/NL | Admins | Older 14-chapter admin guide, text only (screenshot placeholders, February 2026) |
| `images/{en,nl}/*.png` | EN/NL | — | Screenshots captured by `frontend/scripts/capture-user-manual-screenshots.mjs` |

## The member guide

The member guide is **not** a static PDF: the two Markdown files in
`backend/src/main/resources/manual/` are the single source of truth and are rendered to PDF at
runtime by `MemberGuideService`.

- **Who gets it:** every applicant whose membership request an admin approves. The PDF is
  attached to the `join_request.approved` message (email **and** WhatsApp), next to the
  activation link. When the email cannot be used (no address, mail service down, template
  disabled), the WhatsApp fallback in `AccountActivationNotifier` sends the same document —
  guide plus terms when the template selects them (`whatsAppDocumentFor`).
- **Both documents when the terms are selected:** with `attachTerms` on, email carries the
  guide and `membership-terms-vN.pdf` as two attachments; WhatsApp carries a single message, so
  `PdfMergeService` merges both into `ledenhandleiding-en-lidmaatschapsvoorwaarden.pdf`
  (EN: `member-guide-and-membership-terms.pdf`). The editor's **send test** and the WhatsApp
  preview show that same document, so a test never hides an attachment a real message has.
- **Language:** whichever language the message is composed in — the member's preferred
  language, else the organization language (`MessageLanguageService.resolve`). So a Dutch
  member gets `ledenhandleiding.pdf`, an English member `member-guide.pdf`, regardless of which
  language the tenant customized the template in.
- **Placeholders:** `{{app.name}}`, `{{organization.name}}`, `{{organization.contact}}`
  (email, phone, website of the tenant) and `{{login.url}}` (the tenant subdomain). They are
  filled per organization, so the PDF never shows another mosque's details.
- **Supported Markdown:** `#`, `##`, `###` headings, `- ` bullets, `1. ` numbered steps,
  `> ` notes, `**bold**`, blank lines. Tables and images are not rendered.
- **Public link:** `GET /api/public/manuals/member-guide?lang=nl&handle=<org-handle>` serves
  the same PDF without authentication, so it can be shared with members. The
  `{{member.guide.url}}` placeholder in the message templates expands to this link.
- **Editing:** change the Markdown, restart the backend, and run
  `cd backend && ./mvnw -o test -Dtest=MemberGuideServiceTest` to verify that both languages
  still render (the test fails when a placeholder is left unfilled).

### Regenerating the PDF copies in this folder

`member-guide-en.pdf` and `member-guide-nl.pdf` are stand-alone copies without organisation
branding (they fall back to "MemberFlow" and "your organization's administrator"). Regenerate
them after editing the Markdown:

```powershell
cd backend
$env:JAVA_HOME='C:\Program Files\Microsoft\jdk-21.0.11.10-hotspot'   # Mockito needs < JDK 25 on this box
.\mvnw.cmd -o test -Dtest=MemberGuideServiceTest "-Dguide.out.dir=..\docs\user-manual"
```

Without `-Dguide.out.dir` nothing is written; the same test run then only asserts the content.

The guide covers everything a MEMBER role can reach: applying for membership, activating the
account and choosing a password, signing in, resetting a password, account settings, dashboard,
My Profile and family tree, contributions and receipts, documents, inbox, business directory and
My Businesses. Admin-only screens are deliberately not described.

> Note: screenshots in this folder are captured from the demo environment. The `03` and `05`
> images still show older copy ("Submit for approval"); members now publish their own listing
> (**Publish** / **Save & publish**) and no administrator has to approve it.
