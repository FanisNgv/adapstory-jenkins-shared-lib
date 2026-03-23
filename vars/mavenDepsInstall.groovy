// mavenDepsInstall.groovy
// 3-phase Maven dependency install for Java BCs.
// Phase 0: adapstory-master-pom (BOM)
// Phase 1: adapstory-shared-libs root + core modules
// Phase 2: adapstory-identity root + identity-domain
// Phase 3: full adapstory-shared-libs (all starters)
//
// Usage:
//   mavenDepsInstall()               // checkout + install
//   mavenDepsInstall(skipCheckout: true) // install only (deps already checked out)

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    def skipCheckout = config.skipCheckout ?: false

    if (!skipCheckout) {
        checkoutDeps()
    }

    container('maven') {
        timeout(time: Constants.TIMEOUT_MAVEN_DEPS, unit: 'MINUTES') {
            // Phase 0: parent BOM
            sh 'mvn install -T 1C -f _deps/adapstory-master-pom/pom.xml -DskipTests -B -q'

            // Phase 1: shared-libs root POM (non-recursive) + core modules
            sh 'mvn install -T 1C -N -f _deps/adapstory-shared-libs/pom.xml -DskipTests -B -q'
            sh '''
                mvn install -T 1C -f _deps/adapstory-shared-libs/pom.xml \
                    -pl adapstory-build-tools,adapstory-domain-primitives,adapstory-commons \
                    -DskipTests -Dspotless.check.skip -Denforcer.skip -Djacoco.skip \
                    -Dmaven.javadoc.skip -Dmaven.source.skip -B -q
            '''

            // Phase 2: identity root POM (non-recursive) + identity-domain
            sh 'mvn install -T 1C -N -f _deps/adapstory-identity/pom.xml -DskipTests -B -q'
            sh '''
                mvn install -T 1C -U -f _deps/adapstory-identity/pom.xml -pl identity-domain \
                    -DskipTests -Dspotless.check.skip -Dcheckstyle.skip -Dpmd.skip \
                    -Dspotbugs.skip -Denforcer.skip -Djacoco.skip -Dmaven.javadoc.skip \
                    -Dmaven.source.skip -Ddependency-check.skip -B -q
            '''

            // Phase 3: full shared-libs (all starters)
            sh '''
                mvn install -T 1C -f _deps/adapstory-shared-libs/pom.xml \
                    -DskipTests -Dspotless.check.skip -Dcheckstyle.skip -Dpmd.skip \
                    -Dspotbugs.skip -Denforcer.skip -Djacoco.skip \
                    -Dmaven.javadoc.skip -Dmaven.source.skip -B -q
            '''
        }
    }
}

private void checkoutDeps() {
    withAdapstoryCredentials('github') { creds ->
        dir('_deps/adapstory-master-pom') {
            git url: 'https://github.com/adapstory/adapstory-master-pom.git',
                branch: 'main', credentialsId: Constants.CRED_GITHUB
        }
        dir('_deps/adapstory-shared-libs') {
            git url: 'https://github.com/adapstory/adapstory-shared-libs.git',
                branch: 'main', credentialsId: Constants.CRED_GITHUB
        }
        dir('_deps/adapstory-identity') {
            git url: 'https://github.com/adapstory/adapstory-identity.git',
                branch: 'main', credentialsId: Constants.CRED_GITHUB
        }
    }
}
