// mavenBuildTest.groovy
// Runs mvn verify with configurable skip flags.
//
// Usage:
//   mavenBuildTest()
//   mavenBuildTest(skipTests: true, skipChecks: true)

def call(Map config = [:]) {
    def skipTests = config.skipTests ?: false
    def skipChecks = config.skipChecks ?: false
    def workDir = config.workDir ?: 'service'

    container('maven') {
        dir(workDir) {
            script {
                def skipChecksFlags = skipChecks ?
                    '-Dcheckstyle.skip=true -Dpmd.skip=true -Dspotbugs.skip=true -Dspotless.check.skip=true -Dodc.skip=true -Djacoco.skip=true' : ''

                if (skipTests) {
                    sh "mvn verify -T 1C -Dmaven.test.skip=true -Dmaven.javadoc.skip=true ${skipChecksFlags} -B"
                } else {
                    sh "mvn verify -T 1C -Dsurefire.useSystemClassLoader=false -Dmaven.javadoc.skip=true ${skipChecksFlags} -B"
                }
            }
        }
    }
}
