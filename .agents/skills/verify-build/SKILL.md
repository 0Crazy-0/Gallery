---
name: verify-build
description: Use this skill whenever finishing an implementation or refactoring task to verify that the project compiles and builds cleanly.
---

# Verify Build

When finishing any implementation or refactoring task, run the following command in the project root to verify that everything compiles and builds cleanly:

```bash
./gradlew compileFossDebugKotlin assembleDebug :app:lintFossDebug :app:testFossDebugUnitTest
```
