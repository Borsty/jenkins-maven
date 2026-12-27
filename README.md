# Maven Step Plugin for Jenkins

Runs Maven from a Pipeline, without `sh`, and tells you why a build failed:

```groovy
maven 'clean verify'
```

- **Why it failed**, right on the build page: the failed tests with line and message, or the compiler errors
- **Modules** with status, duration and test counts
- **Test results** of Surefire and Failsafe are published, no `junit` step needed
- **Settings** from the [Config File Provider](https://plugins.jenkins.io/config-file-provider/), with credentials
- **Shares downloads** between the nodes, if you switch it on: less traffic, faster builds on fresh nodes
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
| `localRepository` | Directory instead of `~/.m2/repository`, relative to the current directory. With `'.m2'`, every workspace has its own. |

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

`mavenEnv` takes `maven`, `jdk`, `settings`, `globalSettings` and `localRepository`, like the `maven` step. A tool that calls the Maven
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

## Share downloads between nodes

A fresh node has an empty local repository, so its first build downloads everything. With sharing, Maven looks for a file
in this order:

1. the local repository, as always
2. the shared files of the same node
3. the other nodes
4. the repository, such as Nexus or Maven Central

It is off by default. Switch it on in *Manage Jenkins » System » Maven step*, or with Configuration as Code:

```yaml
unclassified:
  mavenStep:
    sharing:
      port: 8317
```

| Option | Default | |
|---|---|---|
| `port` | `8317` | TCP port on which the nodes reach each other |
| `keepDays` | `14` | Shared files that no build has used for this many days are removed |
| `cleanLocalRepository` | `false` | Also remove these files from the local repository |
| `trustNodes` | `false` | Also take POMs and checksums from other nodes, see [below](#trust-the-nodes) |

It works in the `maven` step and inside of `mavenEnv`, but not for a plain `sh 'mvn …'`. The last lines of the Maven
output tell what it did:

```
Shared artifacts: 139 from other nodes (80.7 MB), 0 from this node, 0 downloaded
```

*Manage Jenkins » Shared Maven artifacts* shows which nodes take part and how much they share.

### Network

- **Allow TCP port 8317 between the nodes**, and only between them, in firewalls and security groups. Jenkins itself does
  not need it. The transfer is not encrypted. Requests need a token that Jenkins creates and gives to the nodes.
- If the port is taken, such as by a second agent on the same machine, that agent uses any free port.
- If others reach a node at another address, such as an agent in a container, set `MAVEN_SHARE_ADDRESS` in the
  environment of the agent, to `host` or `host:port`.
- If no other node answers, Maven downloads from the repository as usual.

### Trust the nodes

By default, Maven still asks the repository for the checksum of every file and for the POMs. So another node cannot slip
in a different file. This saves most of the traffic, but not much time.

With `trustNodes: true`, Maven does not ask the repository at all if another node has the file. That is much faster, but
a manipulated build on one node can then influence the builds on all others. Leave it off if builds that you do not
trust run on these nodes, such as pull requests from strangers.

In both cases, a build can read the token on its node, and with it the shared files of all nodes. Do not share between
nodes if some of their jobs must not see the artifacts of others.

A Spring Boot project with 85 MB of dependencies from Maven Central, on nodes with an empty local repository:

| | Default | `trustNodes` |
|---|---|---|
| First node | 14.5 to 16 s | 24 to 26 s |
| Other nodes | 12 to 14 s | 3.6 to 3.7 s |

### Limits

- Linux nodes only, and never the built-in node.
- Snapshots are not shared.
- It does not work inside of `docker.inside`.
- The shared files are in `caches/maven-share` in the root directory of the agent. They are hard links to the local
  repository, so they need no extra space if both are on the same file system.
- If all nodes are gone, so are the shared files. The next build downloads them again.

## Works well with

Optional, this plugin needs none of them:

- [Docker Build](https://github.com/Borsty/jenkins-docker-build) puts the jar into an image, for simple Dockerfiles without Docker
- [Docker Service](https://github.com/Borsty/jenkins-docker-service) starts databases and other services that integration tests need

## Good to know

- The plugin does not guess from the log. It adds a small extension to the Maven call, which reports modules, plugins and
  errors. Only for errors before that, such as an unknown option, it takes the `[ERROR]` lines.
- Only reports that this Maven call wrote are published, not those of earlier builds in the same workspace.
- The passwords in the settings are hidden in the log. The settings file is deleted after the build.
- `--batch-mode` and `--no-transfer-progress` are always set, so Maven has to be 3.6.1 or newer.
- If your project sets `maven.ext.class.path` in `.mvn/maven.config`, the one of the plugin replaces it. Extensions in
  `.mvn/extensions.xml` are not affected.
- Aborting the build stops Maven.
- Tested with Maven 3.9.16 and 4.0.0-rc-7 on Linux. Sharing was tested between three nodes in containers. Windows agents are supported but not tested yet.

The [Pipeline Maven Integration](https://plugins.jenkins.io/pipeline-maven/) plugin takes another approach: it wraps `sh`
steps in `withMaven` and has many more publishers, such as downstream triggers.

## Development

`mvn verify` builds and tests the plugin, `mvn hpi:run` starts a Jenkins with it. Needs JDK 21 and Maven 3.9.6 or newer.

## License

[MIT](LICENSE)
