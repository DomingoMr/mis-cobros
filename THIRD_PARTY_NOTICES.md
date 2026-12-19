# Third-party notices and licence scope

The project's own application code is provided for technical evaluation under
[LICENSE](LICENSE). That permission does not replace existing file-level licences,
third-party dependency terms or rights in names and visual assets.

## Existing MIT scope in the contract

[NotificationEvidenceRegistry.sol](Blockchain/contracts/NotificationEvidenceRegistry.sol)
retains its existing `SPDX-License-Identifier: MIT`. That file-level declaration is
an explicit exception to the general reserved-rights policy. The
[MIT licence text](https://spdx.org/licenses/MIT.html) describes that scope; it is not
a repository-wide grant for the backend, frontend or brand assets.

The contract imports OpenZeppelin Contracts rather than vendoring its source.
`@openzeppelin/contracts` is locked at **5.6.1** and declares **MIT**. Preserve its
applicable licence and copyright notices if copying, flattening or redistributing
that source. The `UNLICENSED` declaration in the contracts package describes the
package's general policy; it does not remove a licence already stated in a file.

## MC FINTECH visual identity

The logo in [FrontEnd/public/logo.png](FrontEnd/public/logo.png) is included with
permission for use in this project. The project licence grants no separate rights
to the logo or MC FINTECH brand, and does not claim that they belong exclusively
to the application author.

## Frontend dependencies

The versions below are the resolved versions in the committed
[frontend lockfile](FrontEnd/package-lock.json), rather than the version ranges
in [package.json](FrontEnd/package.json).

| Direct runtime dependency | Locked version | Declared licence |
| --- | --- | --- |
| React / React DOM | 19.2.6 | MIT |
| TanStack React Query | 5.100.14 | MIT |
| React Router DOM | 7.18.8 | MIT |
| Zod | 4.6.7 | MIT |
| Lucide React | 1.16.0 | ISC |
| oidc-client-ts | 3.5.0 | Apache-2.0 |

Build and test packages retain their respective terms. For example, TypeScript
5.9.3 declares Apache-2.0; Vite, ESLint, Vitest and the Testing Library packages
have their own package notices. The transitive inventory also contains licences
such as CC-BY-4.0 (`caniuse-lite`) and Python-2.0 (`argparse`). It is not all MIT.

## Contract development dependencies

Resolved versions and package metadata are recorded in the
[contracts lockfile](Blockchain/package-lock.json).

| Dependency | Locked version | Declared licence |
| --- | --- | --- |
| OpenZeppelin Contracts | 5.6.1 | MIT |
| Hardhat | 2.30.0 | MIT |
| Hardhat Toolbox | 5.0.0 | MIT |
| TypeScript | 5.9.3 | Apache-2.0 |
| dotenv | 16.6.1 | BSD-2-Clause |
| solidity-coverage | 0.8.17 | ISC |

Transitive tooling includes MPL-2.0 Ethereum/RLP packages and LGPL-3.0
`web3-utils`. Some older packages record licence information under the legacy
`licenses` field in their distributed `package.json`; absence of the modern
lockfile field alone does not establish that a package is unlicensed. Inspect
its distributed licence text and notices before redistributing it.

## Backend dependencies

[Backend/pom.xml](Backend/pom.xml) declares the direct dependencies and imported
BOMs. Maven resolves additional dependencies with their own terms.

| Dependency family | Version / resolution | Declared licence |
| --- | --- | --- |
| Spring Boot, starters and parent | 4.0.10 | Apache-2.0 |
| Flyway Database PostgreSQL | 11.14.1, managed by the Spring Boot BOM | Apache-2.0 |
| PostgreSQL JDBC | 42.7.14, managed by the Spring Boot BOM | BSD-2-Clause |
| Web3j Core | 5.0.2 | Apache-2.0 |
| AWS SDK SESv2 | 2.25.70, managed by the AWS SDK BOM | Apache-2.0 |
| Twilio Java | 12.1.1 | MIT |
| Testcontainers, test scope | 1.21.4 | MIT |
| H2, test scope | 2.4.240, managed by the Spring Boot BOM | MPL-2.0 or EPL-1.0, according to its [licence page](https://h2database.com/html/license.html) |

These declarations are taken from the relevant POMs and package notices. The
table is an index of the main direct families, not a complete licence bundle
for every transitive JAR.

## Distribution and maintenance

Dependency installation directories, downloaded JARs and generated build output
are not vendored in this source tree. If distributing a bundle, container,
compiled application or copied dependency source separately, retain the licence
texts, attribution and notices required by the components actually included.
The project's evaluation permission does not relicense those components.

When updating dependencies, consult the new lockfiles, POMs and distributed
licence texts and update this index where its versions or scope change. Optional
analysis tools retain the terms of their own distributions.
