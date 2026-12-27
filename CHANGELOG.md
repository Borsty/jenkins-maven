# Changelog

## v0.3

- **New:** nodes share downloaded artifacts, so a fresh node hardly needs the repository (off by default, Linux only, port 8317 between the nodes)
- **New:** `localRepository` for the step and `mavenEnv`

## v0.2

- **New:** `mavenEnv` for tools that call Maven themselves, such as Snyk
- README explains the return value

## v0.1

- First release: `maven` runs Maven without `sh`
- Shows the cause of a failure, the modules and the tests
