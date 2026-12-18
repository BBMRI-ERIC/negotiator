# Negotiator v3.25.0

**Release Date:** December 2026  
**Full Changelog:** [v3.24.2...v3.25.0](https://github.com/BBMRI-ERIC/negotiator/compare/v3.24.2...v3.25.0)

## Highlights

### Manage representatives in LS Login

Network Managers can now **manage resource representatives in LS Login from the Governance Management page**. A representative that a Network Manager adds or removes there joins or leaves the representative group of that resource in LS Login. Available where enabled by your Negotiator administrators. <!-- #1126, #834, #1429, #1430 -->

## Improvements

- The top navigation bar has a new layout for desktop and mobile screens. The notifications and profile menus now have a close button. <!-- #1310 -->
- Administrators can set the text and logo of the login button, and an optional heading above it, in **UI Configuration > Login page Settings**. <!-- #1366, #1360 -->
- In negotiation messages, the channels are now called **Request-wide** and **1:1**, because only the participants of a request see them. <!-- #1351, #1350 -->
- In the message box, **Ctrl+Enter** (**⌘+Enter** on macOS) sends the message. <!-- #1348, #1347 -->
- Long negotiation titles now end after a set number of lines. A tooltip on a cut title shows the full title. Long form answers show a **Show more** button. <!-- #1346, #1447, e3db36566f, #1273 -->
- Information elements in access forms no longer show an (i) icon. The access form editor no longer lets you make them required. <!-- #1358, #1314 -->
- A message by the request author no longer shows the **Admin** tag next to **Author**. <!-- #1384, #1375, #1379 -->
- In Admin Settings, **Email Templates** is now **Templates**, because the same templates also shape PDF exports. <!-- #1370, #1372 -->
- Email notifications and PDF exports show the current year in their copyright line. <!-- #1370, #1371 -->

## Bug Fixes

- Email notifications in Outlook now show the logo at its correct size. <!-- #1370, #1321 -->
- On the negotiation page, a status change for all resources of an organization now changes that organization only. The status menu closes after you choose an option. <!-- #1337, #1311, #1324 -->
- On the negotiation page, actions such as **Conclude** and **Pause** disappear as soon as the negotiation concludes, without a page reload. <!-- #1419, #1241 -->
- In the request form, choice fields now show the options of the value set that the field uses. <!-- #1343, #1325 -->
- The PDF export of a negotiation no longer fails when a section of the request is longer than one page. <!-- #1389, #1387, #1388 -->
- The footer and the login page now show the copyright text from **UI Configuration > Footer Settings**, with `{year}` replaced by the current year. <!-- #1421, #1373 -->
- In **Admin Settings > Webhooks**, you can now delete a webhook that has a secret. <!-- #1425, #1272 -->
- In a file field of the request form, a new file now replaces the previous attachment. Each file uploads only once. <!-- #1431, #1427 -->
- In **Admin Settings > Access Forms**, saving an access form now keeps a changed **Form Name**. <!-- #1174, #1170 -->
- The edit page of a request no longer hangs on its loading spinner when its access form has a section that is new since the last save of the request. <!-- #1445, #1444 -->
- In Admin Settings, the selected sidebar item now uses the button colour from UI Configuration. <!-- #1426, #1238 -->

This release also includes maintenance and security updates.

*Thank you to all contributors who made this release possible: [@tmilost](https://github.com/tmilost), [@stetsche](https://github.com/stetsche), [@ondraholis](https://github.com/ondraholis), [@fuchs-an](https://github.com/fuchs-an), [@asulis](https://github.com/asulis), [@konradlang](https://github.com/konradlang) and [@svituz](https://github.com/svituz)!*

**License:** GNU Affero General Public License v3.0  
**Developed by:** [BBMRI-ERIC](https://bbmri-eric.eu)

# Negotiator v3.24.0

**Release Date:** June 2026  
**Full Changelog:** [v3.23.0...v3.24.0](https://github.com/BBMRI-ERIC/negotiator/compare/v3.23.0...v3.24.0-rc1)

## What's New

### Requests with Collaborators

![Share Requests with Collaborator](/public/v3.24.0-collaborators.gif)

You can now **share requests with collaborators**. This allows you to involve other users in the negotiation process, enabling better collaboration and communication within your team.

## User Interface Improvements

- Display proper file icon and name depending on file type depending on file type
- Rearranged negotiation filter controls

## For Administrators

### Deployment Updates

- Added feature flag for exports
- Added organization resource state override feature flag
- Implemented GET /v3/negotiations/{negotiationId}/posts/{postId} with visibility-aware access control
- Added option to use a simplified resource state machine

## Bug Fixes

- **Administration**: Additional authorization for admins to remove resources from negotiation
- **Administration**: Fixed broken edit resource pagination
- **Administration**: Fixed setting the correct version of wizard
- **Access Forms**: Fixed Info icon / status dropdown button openable when not updatable

## Dependency Updates

We've updated various components to their latest versions for improved security and performance and made some replacements:
- replaced Flying Saucer with iText pdfHTML
- remove unused EclipseLink MOXy
- remove unused backend dependencies
- remove unused loki-logback-appender
- remove webflux and netty
- added commons lang3 explicitly
- eclipse-temurin from 1038345 → 9697560
- js-yaml from 4.3.1 → 4.3.2
- nginxinc/nginx-unprivileged from 1.31.3-perl → 1.31.4-perl
- org.apache.pdfbox:pdfbox from 3.0.5 → 3.0.8
- org.postgresql:postgresql from 42.7.11 → 42.7.13
- vue-chartjs from 5.3.2 → 5.3.3
- io.netty:netty-resolver-dns-native-macos from 4.1.119.Final → 4.2.17.Final
- sass from 1.97.1 → 1.102.0
- vite from 6.4.1 → 8.1.5
- update vite to latest
- spring managed dependency cleanup
- yarn version 1 → 4

*Thank you to all contributors who made this release possible: [@tmilost](https://github.com/tmilost), [@stetsche](https://github.com/stetsche), [@ChrisiSailer](https://github.com/ChrisiSailer), [@ondraholis](https://github.com/ondraholis) and [@fuchs-an](https://github.com/fuchs-an)!*

**License:** GNU Affero General Public License v3.0  
**Developed by:** [BBMRI-ERIC](https://bbmri-eric.eu)

# Negotiator v3.23.0

**Release Date:** June 2026  
**Full Changelog:** [v3.22.0...v3.23.0](https://github.com/BBMRI-ERIC/negotiator/compare/v3.22.0...v3.23.0)

## What's New


*Thank you to all contributors who made this release possible!*

**License:** GNU Affero General Public License v3.0  
**Developed by:** [BBMRI-ERIC](https://bbmri-eric.eu)

# Negotiator v3.22.0

**Release Date:** May 2026  
**Full Changelog:** [v3.21.0...v3.22.0](https://github.com/BBMRI-ERIC/negotiator/compare/v3.21.0...v3.22.0)

## What's New


*Thank you to all contributors who made this release possible!*

**License:** GNU Affero General Public License v3.0  
**Developed by:** [BBMRI-ERIC](https://bbmri-eric.eu)

# Negotiator v3.21.0

**Release Date:** April 2026  
**Full Changelog:** [v3.20.0...v3.21.0](https://github.com/BBMRI-ERIC/negotiator/compare/v3.20.0...v3.21.0)

## What's New

### Merge Drafted Requests

![Merge Drafted Requests](/public/v3.21.0-merge_drafted_requests.gif)

You can now **merge drafted negotiation requests** into existing negotiations. This allows you to combine related access requests, reducing duplication and streamlining your workflow. Draft negotiations also feature:

- **Auto redirect to edit mode** when opening draft negotiations
- **Resource removal** from draft negotiations
- **Draft deletion** support
- Visibility controls for adding resources based on creation date

### Discovery Services for Additional Resources

![Available Discovery Services](/public/v3.21.0-available_discovery_services.gif)

A new feature lists **available discovery services** when adding additional resources to a negotiation, making it easier to find and include the right resources from connected services.

### Privacy and Access Policy Configuration

Administrators can now configure **Privacy Policy** and **Access Policy** links directly from the backend. These settings are stored in the database with a dedicated migration, providing a centralized way to manage legal and compliance links displayed to users.

## User Interface Improvements

- Small UI style improvements across the platform
- Fixed notification badge number sizing for better readability
- Improved **avatar display**: acronym logic now correctly uses the first initial of the first and last word, and displays only two letters
- Updated navigation and resource display for clarity and consistency
- Vue Tour component rewritten from Options API to Composition API for better maintainability

### Webhooks System

A comprehensive **webhooks system** has been introduced, enabling external systems to receive real-time notifications about events in the Negotiator. Key capabilities include:

- **Event-driven notifications**: Automatically trigger webhooks on negotiation state changes and resource events
- **Structured payloads**: Well-defined data models with consistent event type, timestamp, and state transition fields
- **Re-delivery support**: Failed webhook deliveries can be retried with a dedicated redeliver button
- **Improved error handling**: Better handling of delivery failures with detailed status tracking
- **Simplified management UI**: Cleaner webhook display for easier configuration

## Bug Fixes

- **SSL Verification**: Safer SSL verification bypass for test configurations
- **Access Forms**: Fixed required and applicable fields; fixed initial load for option-only access forms
- **Authentication**: Fixed expired access token handling and implemented silent token renewal callbacks
- **Network Manager**: Fixed permissions for network managers to access negotiations in their network
- **Login Page**: Fixed spacing and overflow issues
- **Privacy Policy**: Fixed link migration and defaults; handle empty link configurations gracefully
- **Notifications**: Fixed notification text and replaced incorrect alert type
- **Headers**: Safe and robust header naming for legacy browsers
- **Frontend Build**: Process placeholders for all JS chunk files; convert absolute URLs to relative paths

## For Administrators

### Deployment Updates

- Updated Trivy action version for security scanning
- Debug mode available in development environment
- Test certificate error messages for easier SSL troubleshooting

## Dependency Updates

We've updated various components to their latest versions for improved security and performance:

- Vue 3.5.22 → 3.5.27
- Vue Router 4.5.0 → 5.0.1
- oidc-client-ts 3.1.0 → 3.4.1
- @vitejs/plugin-vue 5.2.1 → 6.0.3
- @eslint/js 9.39.0 → 10.0.1
- eslint-plugin-vue 9.32.0 → 9.33.0
- axios 1.13.5 → 1.13.6
- core-js 3.47.0 → 3.48.0
- Multiple security patches across npm and GitHub Actions dependencies

*Thank you to all contributors who made this release possible: [@tmilost](https://github.com/tmilost), [@stetsche](https://github.com/stetsche), [@RadovanTomik](https://github.com/RadovanTomik), [@ChrisiSailer](https://github.com/ChrisiSailer), [@konradlang](https://github.com/konradlang)!*

**License:** GNU Affero General Public License v3.0  
**Developed by:** [BBMRI-ERIC](https://bbmri-eric.eu)

---

# Negotiator v3.20.0

**Release Date:** March 2026  
**Full Changelog:** [v3.19.0...v3.20.0](https://github.com/BBMRI-ERIC/negotiator/compare/v3.19.0...v3.20.0)

## What's New

### Interactive Guided Tours

![Interactive Guided Tour](/public/v3.20.0-interactive_guided_tour.gif)

We've introduced **interactive guided tours** to help you get started with the Negotiator more easily! These step-by-step tutorials walk you through key features of the platform, including:

- Navigation menu overview
- How to filter and sort negotiations
- Managing your negotiations
- Admin settings (for administrators)
- Governance page walkthrough

The tours appear automatically for new users and can be restarted anytime from the help menu.

### Custom Negotiation Display ID

![Negotiation ID and Search for title text](/public/v3.20.0-filter_and_negotiation_id.gif)

Negotiations now support a **customizable Display ID** that can be viewed and edited. This allows your organization to use your own reference numbers alongside the system-generated IDs, making it easier to track negotiations in your internal systems.

---

### Improved Email Notifications

#### Email Threading

Emails related to the same negotiation are now **grouped together** in your inbox. This makes it much easier to follow conversations and track the history of a negotiation without searching through scattered messages.

#### New Representative Notifications

When you are added as a representative to a resource, you will now receive a **welcome email notification** with links to all relevant negotiations. This ensures you never miss important access requests that need your attention.

### Better Network Experience

- **Draft negotiations** are now excluded from network listings and statistics, giving you a cleaner view of active negotiations
- Fixed an issue where resource representatives weren't displaying correctly for network organizations

## User Interface Improvements

### Consistent Design

We've refreshed the interface with a more consistent look and feel:

- Unified button styles across all pages
- Improved badge components for status indicators
- Better timestamp displays
- Cleaner table layouts with improved accessibility

### Search Improvements

- Representative search has been split into **two separate fields** for name and email, making it easier to find the right person
- Better handling when no search results are found

## For Administrators

### Customizable Appearance

- **Custom favicon**: Administrators can now set a custom browser tab icon through the UI settings

- **Open Sans font**: The interface now uses the Open Sans font for improved readability

### Email Configuration

- **Rate limiting**: New configurable parameters to control email sending frequency, helping prevent delivery issues with mail servers that have strict limits
- **Configurable delay**: Added delay between sending emails to improve deliverability

### Deployment Updates

- Updated Traefik configuration for improved routing
- HTTP request logging now available for better troubleshooting
- Updated Docker images to Node.js LTS 24.11.0

### Analytics

- Improved Matomo analytics integration
- Better cookie consent banner handling
- Fixed issues with local storage access when disabled

## Bug Fixes

- **PDF Generation**: Fixed an issue where form fields appeared in the wrong order in generated PDF documents
- **Access Forms**: Fixed missing elements when updating access forms
- **Form Display**: Fixed formatting of new lines in negotiation payload view
- **Login Page**: Improved error handling and display name fallbacks
- **Filter Tables**: Fixed an error when filtering negotiations with null values

## Dependency Updates

We've updated various components to their latest versions for improved security and performance, including Bootstrap 5.3.8, Vue 3.5, and multiple security patches.

*Thank you to all contributors who made this release possible!*

**License:** GNU Affero General Public License v3.0  
**Developed by:** [BBMRI-ERIC](https://bbmri-eric.eu)
