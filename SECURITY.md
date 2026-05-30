# Security Policy

## Reporting a Vulnerability

If you discover a security vulnerability in BetaMuncher, please report it responsibly.

**Do not open a public GitHub issue for security vulnerabilities.**

Instead, please email: **security@betamuncher.com**

Include the following in your report:

- Description of the vulnerability
- Steps to reproduce
- Potential impact
- Suggested fix (if any)

## Response Timeline

- **Acknowledgment**: Within 48 hours of your report
- **Assessment**: Within 7 days we will assess the severity
- **Fix**: Critical vulnerabilities will be addressed as soon as possible
- **Disclosure**: We will coordinate disclosure timing with you

## Scope

This security policy covers:

- The BetaMuncher Android app (this repository)
- The BetaMuncher website and API (betamuncher.com)
- Data handling and privacy practices
- Crash reporting data sent to Sentry (opt-out available)
- Product analytics data sent to PostHog (opt-out available)

## What We Consider In-Scope

- Authentication bypass or session hijacking
- Data leakage (cookie exposure, device ID exposure)
- Improper handling of Google Play session cookies (`CookieStore`, `PlayCookieHelper`, WebView login flow)
- SQL injection or other injection attacks
- Cross-site scripting (XSS) on the website
- Unauthorized access to user data
- Privacy violations in data collection or transmission

## What We Consider Out-of-Scope

- Vulnerabilities in third-party dependencies (report upstream)
- Social engineering attacks
- Denial of service attacks
- Issues in Google Play Store infrastructure

## Recognition

We appreciate responsible disclosure and will credit reporters (with permission) in our release notes.
