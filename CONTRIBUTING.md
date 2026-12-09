# Contributing to Material VPN

Thanks for helping improve Material VPN. Contributions of all sizes are welcome — bug fixes, performance work, UI polish, docs, and translations.

This project is maintained by a small team, so please keep changes focused and be patient with review.

## Before you start

- **Small fixes** (typos, docs, obvious bugs, UI polish): open a PR directly.
- **New features or larger refactors**: open an issue first so we can agree on the approach before you spend time building it.
- **Security issues**: do **not** open a public issue. See [Security](#security).
- One PR should do one thing. Split unrelated changes into separate PRs.

## Developer Certificate of Origin (DCO)

Every commit must be signed off:

```bash
git commit -s -m "your message"
```

This adds:

```text
Signed-off-by: Your Name <you@example.com>
```

The DCO is a per-commit statement that you wrote the contribution or have the right to submit it under the project's license. It is not a copyright assignment and does not require signing a separate agreement.

## Licensing

- The application code in this repository is **MIT-licensed**. By contributing, you agree that your contribution is provided under the MIT License.
- Only submit code you have the right to license under MIT.
- The Windows and Android clients bundle **sing-box / libbox**, which is **GPL-3.0**. Do not copy GPL-licensed code into the MIT application code. Changes to build scripts or configuration that merely consume the bundled binary are fine.
- Do not add dependencies with licenses incompatible with MIT without discussing it first.

## AI-assisted contributions

AI-assisted code is allowed, but:

- **Disclose it** in the PR description and say which parts were AI-assisted.
- **You are responsible** for the result. Understand the code, test it, and be ready to explain it during review.
- Do not submit generated code you cannot maintain or that you have not reviewed.
- Low-effort, unreviewed, or speculative AI-generated PRs may be closed.

## Development setup

### Windows

```powershell
dotnet build -c Release windows/VpnClient.sln
dotnet run --project windows/src/UI/MaterialVpn.csproj
dotnet test windows/VpnClient.sln -c Release
```

The app needs administrator rights to create the Wintun adapter, so run it elevated when testing a connection.

### Android

JDK 17 and Android SDK API 36 are required. See [`android/README.md`](android/README.md) for the full toolchain and libbox build details.

```bash
cd android
./gradlew spotlessCheck
./gradlew :core:domain:test :core:tunnel:test :app:testDebugUnitTest
./gradlew :app:assembleDebug :app:lintDebug
```

## Tests and style

- **Tests are required for behavior changes.** Add or update the relevant xUnit/Kotlin tests.
- Match the existing style, naming, and structure of the surrounding code.
- Do not commit credentials, subscription URLs, real UUIDs, server addresses, or generated runtime configuration.
- CI must pass before a PR is merged. A maintainer approval is also required.
- PRs are merged with **squash merge**.

## Pull requests

- Branch from `main` and give the branch a short, descriptive name.
- Describe **what changed and why**, and link the related issue if there is one.
- List the tests you ran and any platform-specific checks (Windows, Android, or both).
- Keep the diff reviewable. Unrelated cleanup belongs in another PR.
- Respond to review comments; maintainers may push small fixes directly or ask for a follow-up.

## Translations

Translation PRs are accepted directly against the Android resource files:

```text
android/app/src/main/res/values-<locale>/strings*.xml
```

- Copy the English `values/strings*.xml` files and translate the values, not the resource names.
- Keep placeholders and formatting intact (`%1$s`, `%d`, escaped characters).
- Translation PRs must cover the whole Settings tab, including `strings_settings.xml`, so the Settings page is fully translated rather than partially English.
- Do not change layout or behavior in a translation-only PR.
- The Windows client is English-only for now; Windows localization needs to be added first.

## Contributors section

Contributors are welcome to add themselves to the **Contributors** section at the end of the **Settings** page.

- Add one line with your name.
- Link your name to your public profile or social page — GitHub, Mastodon, a personal site, etc.
- Only link to a profile you own or are authorized to represent.
- Keep it to one entry and don't use it for promotion.
- Include the change in the same PR as your contribution, or open a small separate PR.
- Maintainers may edit or remove broken, spammy, impersonating, or inappropriate entries.

## Security

Please report vulnerabilities privately:

1. Use GitHub's **private vulnerability reporting**: repository **Security** tab → **Report a vulnerability**.
2. If you cannot use that form, contact **@Leogimp** through the private contact method listed on their GitHub profile.

Do **not** disclose security issues in public issues, discussions, or pull requests. Include reproduction steps and affected versions where possible. We will acknowledge the report and coordinate a fix and disclosure.

## Code of Conduct

This project adopts the [Contributor Covenant, version 2.1](https://www.contributor-covenant.org/version/2/1/code_of_conduct.html).

### Our Pledge

We as members, contributors, and leaders pledge to make participation in our community a harassment-free experience for everyone, regardless of age, body size, visible or invisible disability, ethnicity, sex characteristics, gender identity and expression, level of experience, education, socio-economic status, nationality, personal appearance, race, caste, color, religion, or sexual identity and orientation.

We pledge to act and interact in ways that contribute to an open, welcoming, diverse, inclusive, and healthy community.

### Our Standards

Examples of behavior that contributes to a positive environment include:

- Demonstrating empathy and kindness toward other people
- Being respectful of differing opinions, viewpoints, and experiences
- Giving and gracefully accepting constructive feedback
- Accepting responsibility and apologizing to those affected by our mistakes, and learning from the experience
- Focusing on what is best not just for us as individuals, but for the overall community

Examples of unacceptable behavior include:

- The use of sexualized language or imagery, and sexual attention or advances of any kind
- Trolling, insulting or derogatory comments, and personal or political attacks
- Public or private harassment
- Publishing others' private information, such as a physical or email address, without their explicit permission
- Other conduct which could reasonably be considered inappropriate in a professional setting

### Enforcement Responsibilities

Community leaders are responsible for clarifying and enforcing our standards of acceptable behavior and will take appropriate and fair corrective action in response to any behavior they deem inappropriate, threatening, offensive, or harmful.

Community leaders have the right and responsibility to remove, edit, or reject comments, commits, code, wiki edits, issues, and other contributions that are not aligned with this Code of Conduct, and will communicate reasons for moderation decisions when appropriate.

### Scope

This Code of Conduct applies within all community spaces, and also applies when an individual is officially representing the community in public spaces. Examples of representing the community include using an official email address, posting via an official social media account, or acting as an appointed representative at an online or offline event.

### Enforcement

Report abusive, harassing, or otherwise unacceptable behavior privately to the maintainer through the contact method listed on **@Leogimp**'s GitHub profile. All complaints will be reviewed and investigated promptly and fairly. Community leaders are obligated to respect the privacy and security of the reporter of any incident.

### Enforcement Guidelines

Community leaders will follow these Community Impact Guidelines in determining the consequences for any action they deem in violation of this Code of Conduct:

#### 1. Correction

**Community Impact**: Use of inappropriate language or other behavior deemed unprofessional or unwelcome in the community.

**Consequence**: A private, written warning from community leaders, providing clarity around the nature of the violation and an explanation of why the behavior was inappropriate. A public apology may be requested.

#### 2. Warning

**Community Impact**: A violation through a single incident or series of actions.

**Consequence**: A warning with consequences for continued behavior. No interaction with the people involved, including unsolicited interaction with those enforcing the Code of Conduct, for a specified period of time. This includes avoiding interactions in community spaces as well as external channels like social media. Violating these terms may lead to a temporary or permanent ban.

#### 3. Temporary Ban

**Community Impact**: A serious violation of community standards, including sustained inappropriate behavior.

**Consequence**: A temporary ban from any sort of interaction or public communication with the community for a specified period of time. No public or private interaction with the people involved, including unsolicited interaction with those enforcing the Code of Conduct, is allowed during this period. Violating these terms may lead to a permanent ban.

#### 4. Permanent Ban

**Community Impact**: Demonstrating a pattern of violation of community standards, including sustained inappropriate behavior, harassment of an individual, or aggression toward or disparagement of classes of individuals.

**Consequence**: A permanent ban from any sort of public interaction within the community.

### Attribution

This Code of Conduct is adapted from the [Contributor Covenant](https://www.contributor-covenant.org), version 2.1, available at [https://www.contributor-covenant.org/version/2/1/code_of_conduct.html](https://www.contributor-covenant.org/version/2/1/code_of_conduct.html).

Community Impact Guidelines were inspired by [Mozilla's code of conduct enforcement ladder](https://github.com/mozilla/diversity).

For answers to common questions about this Code of Conduct, see the [FAQ](https://www.contributor-covenant.org/faq). Translations are available at [https://www.contributor-covenant.org/translations](https://www.contributor-covenant.org/translations).
