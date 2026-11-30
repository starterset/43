# AGENTS.md

## Project Overview

- Target Java 25 LTS and Spring Boot 4.2.0.
- Use the Gradle wrapper. Its version is declared in `gradle/wrapper/gradle-wrapper.properties`.
- The current build applies the Java plugin and configures JUnit Jupiter 6. The source directories are empty.
- Application setup still needs a Java 25 toolchain, the Spring Boot plugin and appropriate starters, and an
  application entry point in `src/main/java`. Keep application configuration in `src/main/resources`.
  Use `bash ./gradlew bootRun` once the plugin and application entry point are in place.

## Build & Verification Commands

Set `JAVA_HOME` to a JDK 25 installation before running the wrapper. Use `bash ./gradlew` on Linux, macOS,
or WSL because the wrapper is tracked without execute permission. Use `gradlew.bat` on Windows.

After modifying Java source files, run all three tasks with `bash ./gradlew testClasses test check`.

- `testClasses` compiles production and test sources.
- `test` runs the tests on JUnit Platform.
- `check` runs the build's verification tasks.

## Java 25 & Modern Coding Conventions
Write idiomatic Java 25 code and avoid legacy boilerplate:
- **Data & Immutability:** Use `record`s for DTOs, value objects, and immutable data carriers.
- **Control Flow:** Use pattern matching for `instanceof` and `switch` expressions, including record patterns.
- **Concurrency:** Prefer virtual threads for I/O-bound tasks when appropriate.
- **Preview features:** Use preview features only when the build explicitly enables them for compilation and execution.
- **Collections & Strings:** Use `SequencedCollection` methods (`getFirst()`, `getLast()`), `List.of()`, `Map.of()`, and text blocks (`"""`).
- **Simple I/O:** Use `java.lang.IO` (`IO.println(...)`) for console/CLI utilities instead of `System.out.println` where appropriate.
- **Null Safety:** Avoid returning `null` from public methods; use `Optional<T>` for absent return values.

## IntelliJ IDEA & Formatting Rules
- **Indentation:** 4 spaces, UTF-8 encoding, 120-character max line length.
- **Imports:** Do not use wildcard (`*`) imports.
- **Dependencies:** Do not add new dependencies to `build.gradle` without explicit approval.
- **Generated Files:** Never edit files inside `target/`, `build/`, or `.idea/`.

## Testing Standards
- Use JUnit Jupiter 6. Use JUnit assertions with the current build and prefer AssertJ once it is available.
- Name test methods descriptively using `shouldDoSomethingWhenCondition` or `@DisplayName`.
- When fixing a bug, write a failing regression test first, then apply the fix.

## Boundaries & Git Hygiene
- Do not modify CI/CD workflows (`.github/workflows/`), `application-prod.*`, or environment secrets.
- Keep diffs focused strictly on the requested task; do not reformat unrelated files.
