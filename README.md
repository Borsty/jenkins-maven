# Maven Step Plugin for Jenkins

Runs Maven from a Pipeline, without `sh`, and tells you why a build failed:

```groovy
maven 'clean verify'
```

- **Why it failed**, right on the build page: the failed tests with line and message, or the compiler errors
- **Modules** with status, duration and test counts
- **Test results** of Surefire and Failsafe are published, no `junit` step needed
- **Settings** from the [Config File Provider](https://plugins.jenkins.io/config-file-provider/), with credentials
- **Survives a restart** of Jenkins: Maven goes on, the step follows it again
- Works with Maven 3 and 4, also with parallel builds (`-T`)

![Maven page of a failed build](docs/maven.png)

The same reason is on the start page of the build, in the last line of the log and in the Pipeline Graph View:

![Build page](docs/build.png)

## Usage

```groovy
pipeline {
  agent any
  tools {
    maven 'maven-3.9'
    jdk 'jdk-21'
  }
  stages {
    stage('Build') {
      steps {
        maven goals: 'clean verify', settings: 'company-settings', profiles: ['ci'], properties: [revision: '1.8.0']
      }
    }
  }
}
```

With the return value:

```groovy
def build = maven 'clean verify'
echo "${build.artifactId} ${build.version}: ${build.tests.passed} tests passed"
```

| Parameter | |
|---|---|
| `goals` | Goals, phases and options as after `mvn`, such as `'clean verify -T 1C -pl shop-api -am'` |
| `settings`, `globalSettings` | ID of a file in *Manage Jenkins » Managed files* or in the folder of the job |
| `profiles` | List of profiles |
| `properties` | Map of user properties (`-D`). Those that are `null`, such as an unset environment variable, are left out. |
| `onTestFailure` | `failure` (default), or `unstable`: Maven also builds the other modules and the pipeline goes on |
| `maven`, `jdk` | Names from *Manage Jenkins » Tools* |

### Return value

`maven` returns a map:

| Key | Type | | Example |
|---|---|---|---|
| `groupId` | String | Of the root project | `com.example` |
| `artifactId` | String | Of the root project | `shop` |
| `version` | String | Of the root project | `1.8.0` |
| `tests.total` | Number | Tests of all modules that this call ran | `120` |
| `tests.passed` | Number | | `117` |
| `tests.failed` | Number | Failures and errors. Only above 0 with `onTestFailure: 'unstable'` | `1` |
| `tests.skipped` | Number | | `2` |
| `durationMillis` | Number | Duration of the Maven call | `48211` |

`groupId`, `artifactId` and `version` are `null` if Maven read no project, as with `maven '--version'`. If the build
fails, the step fails and returns nothing. `mavenEnv` returns the value of its block.

### Which Maven is used

The first one found:

1. `maven` of the step
2. the `tools` block, or `MAVEN_HOME` of the agent
3. the Maven Wrapper (`mvnw`) in the current directory
4. the default in *Manage Jenkins » System » Maven step*
5. the only Maven in *Manage Jenkins » Tools*, if there is just one
6. `mvn` on the `PATH` of the agent

## Other tools that call Maven

Scripts and scanners sometimes call `mvn` themselves. Inside of `mavenEnv`, they get the same Maven, JDK and settings as
the `maven` step. Some examples:

```groovy
// A script of the project that calls mvn
mavenEnv {
  sh './release-notes.sh'
}

// Output that the pipeline needs
def jar = mavenEnv {
  sh script: 'mvn -q -N help:evaluate -Dexpression=project.build.finalName -DforceStdout', returnStdout: true
}

// A scanner that reads the dependencies with Maven, here https://plugins.jenkins.io/snyk-security-scanner/
mavenEnv {
  snykSecurity snykInstallation: 'snyk', snykTokenId: 'snyk'
}
```

`mavenEnv` takes `maven`, `jdk`, `settings` and `globalSettings`, like the `maven` step. A tool that calls the Maven
Wrapper of the project (`mvnw`) instead of `mvn` does not get the settings.

For a bill of materials, no extra step is needed. This writes `target/bom.json` in the CycloneDX format:

```groovy
maven 'verify org.cyclonedx:cyclonedx-maven-plugin:makeAggregateBom'
```

## Defaults for all jobs

In *Manage Jenkins » System » Maven step*, or with Configuration as Code:

```yaml
unclassified:
  mavenStep:
    maven: "maven-3.9"
    settings: "company-settings"
```

Then `maven 'clean verify'` is enough in every pipeline.

## Good to know

- The plugin does not guess from the log. It adds a small extension to the Maven call, which reports modules, plugins and
  errors. Only for errors before that, such as an unknown option, it takes the `[ERROR]` lines.
- Only reports that this Maven call wrote are published, not those of earlier builds in the same workspace.
- The passwords in the settings are hidden in the log. The settings file is deleted after the build.
- `--batch-mode` and `--no-transfer-progress` are always set, so Maven has to be 3.6.1 or newer.
- If your project sets `maven.ext.class.path` in `.mvn/maven.config`, the one of the plugin replaces it. Extensions in
  `.mvn/extensions.xml` are not affected.
- Aborting the build stops Maven.
- Tested with Maven 3.9.16 and 4.0.0-rc-7 on Linux. Windows agents are supported but not tested yet.

The [Pipeline Maven Integration](https://plugins.jenkins.io/pipeline-maven/) plugin takes another approach: it wraps `sh`
steps in `withMaven` and has many more publishers, such as downstream triggers.

## Development

`mvn verify` builds and tests the plugin, `mvn hpi:run` starts a Jenkins with it. Needs JDK 21 and Maven 3.9.6 or newer.

## License

[MIT](LICENSE)
