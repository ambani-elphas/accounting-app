# Security scanning in CI

Project #15. Four tools run on every pull request to `main`. Code scanning results go to the repository's Security tab.

| Tool | What it checks | Runs on | Where results go |
|------|----------------|---------|------------------|
| CodeQL (`security-extended`) | Java and JavaScript source (data flow, injection, unsafe APIs) | push to `main`, PRs, Mondays | Security → Code scanning |
| Semgrep (`p/java`, `p/javascript`, `p/owasp-top-ten`, `p/secrets`) | Source, config and workflow files, pattern rules | push to `main`, PRs, Mondays | Security → Code scanning |
| OWASP ZAP baseline | The running app over HTTP (passive scan: headers, cookies, info leaks) | PRs, Mondays | `zap-report` artifact on the run |
| Dependabot | Maven dependencies and GitHub Actions versions | Mondays | Pull requests labelled `dependencies` |

All four report without failing the build for now. Once the open findings below are closed, CodeQL and ZAP become required checks next to "Build and test".

## First run: what each tool found

These are the results from the first scans on PR #12, commit `985942a`.

### CodeQL: 0 alerts

CodeQL found nothing in either language. That is expected. The one data-flow bug a JavaScript query would catch, stored XSS through `innerHTML` (X-01), was fixed in PR #11 before this scan existed.

CodeQL does not model missing access control, so it said nothing about the open endpoints (S-01) or the H2 console (E-01). Both were fixed by hand in #13.

### Semgrep: 15 alerts, all fixed in this PR

| Rule | Count | Verdict | Fix |
|------|-------|---------|-----|
| `github-actions-mutable-action-tag` | 13 | Real (supply chain) | Every `uses:` is pinned to a full commit SHA, with the version in a comment (`# v5.1.0`). Someone who moves a tag can no longer change what CI runs. Dependabot still raises upgrade PRs for SHA pins and updates the comment. |
| `dependabot-missing-cooldown` | 2 | Real (supply chain) | Both ecosystems now have `cooldown: default-days: 7`. A new release has to be a week old before Dependabot proposes it, which skips most hijacked releases that get pulled within days. |

None of the 15 were in application code. All of them were in the CI files, most of them added by this PR.

### OWASP ZAP baseline: 0 failures, 7 warnings, 64 passes

ZAP crawled 11 URLs.

| ZAP rule | Verdict | Action |
|----------|---------|--------|
| 10063 Permissions Policy header not set | Real, low | **Fixed.** `Permissions-Policy` turns off camera, microphone, geolocation, payment, USB and fullscreen. |
| 90004 Cross-Origin-Embedder-Policy missing | Real, low | **Fixed.** Added `Cross-Origin-Opener-Policy: same-origin`, `Cross-Origin-Embedder-Policy: require-corp` and `Cross-Origin-Resource-Policy: same-origin`. Every asset is same-origin, so nothing breaks. |
| 10031 User controllable HTML element attribute (potential XSS) | False positive | ZAP submitted the form with `type=EXPENSE` and then found `EXPENSE` in the static `<option value="EXPENSE">`. The page is a static file and reflects nothing from the request. |
| 10027 Information disclosure: suspicious comments | False positive | The comment in `app.js` explains the XSS fix and quotes a sample payload. It leaks nothing about the system. |
| 10049 Storable and cacheable content | Informational | Spring Security (#13) now sends `Cache-Control: no-store` on every response. |
| 10109 Modern web application | Informational | ZAP detected a JavaScript app and suggests the AJAX spider. Not a vulnerability. |
| 90005 Sec-Fetch-Dest header missing | Informational | This checks request headers sent by ZAP's crawler, not anything the app sends. |

The header fixes are covered by `XssProtectionTest.dashboardIsCrossOriginIsolatedAndHasNoPowerfulFeatures`.

### Dependabot: no PRs yet

Version updates start after this file reaches `main`, on the next Monday run. Expect Spring Boot (3.3 is past open-source support, threat model D-01) and the GitHub Actions majors that are newer than the pinned ones.

Dependabot *alerts* (known CVEs in dependencies) are turned off in the repository settings. Turning them on is a one-click change under Settings → Advanced Security.

## After #13 (sign-in): ZAP baseline on PR #18

ZAP now scans an app where every page needs a signed-in user, so it mostly sees 401 responses. 0 failures.

| ZAP rule | Verdict | Action |
|----------|---------|--------|
| 10054 Cookie without SameSite attribute | Real, low | **Fixed.** Spring Security saved each rejected anonymous request in a server-side session, which set a `JSESSIONID` cookie with no SameSite. The app is now stateless, the warning is gone, and `CsrfCookieOverHttpTest` checks that no session cookie is set. The CSRF cookie is `SameSite=Strict`, checked over real HTTP. |
| 10112 Session management response identified | Informational | Still reported after the fix. ZAP's heuristic treats the `XSRF-TOKEN` cookie as a session token; there is no session cookie. |
| 10010 Cookie no HttpOnly flag | By design | `XSRF-TOKEN` must be readable by the dashboard's JavaScript so it can send the token back in a header. It holds no credentials. |
| 10105 Weak authentication method | Accepted for now | HTTP Basic over plain HTTP sends the password with every request. Basic is fine over HTTPS; the deployment project (#51) puts TLS in front, and threat model I-02 tracks it. |
| 10049 Non-storable content | Informational | Spring Security sends `Cache-Control: no-store`, which is what we want for signed-in pages. |
| 90005 Sec-Fetch-Dest header missing | Informational | Same as before: about ZAP's own requests. |

## Deferred

| Item | Why it waits | Tracked in |
|------|--------------|------------|
| ~~No authentication on `/api/**`~~ | Fixed in #13 (Spring Security, HTTP Basic, viewer and accountant roles) | threat model S-01 |
| H2 console without CSP | Still excluded from the header filter, but now only exists in the `dev` profile and needs the accountant role | threat model E-01 |
| ZAP full (active) scan, signed in | The baseline runs anonymously, so since #13 it mostly sees 401 responses. A signed-in active scan needs ZAP authentication config and a disposable environment. | Follow-up |
| `semgrep/semgrep` container not pinned by digest | Low risk (official image), but it is the same class of issue as the action tags | Follow-up PR |

## Triage rules

- Fix it, or mark it as a false positive in the Security tab with a one-line reason. Every alert gets one or the other.
- A real finding that can't be fixed in the same PR gets a row in the Deferred table above with the issue or roadmap number that will fix it.
- Rule changes or suppressions in config are reviewed like code. No blanket `nosemgrep`.
