// computeImageTag.groovy
// Computes image tag in format YY.MM.DD-<9-char-sha>.
// Sets env.IMG_TAG for use in subsequent stages.
//
// Usage:
//   computeImageTag()                    // auto from git
//   computeImageTag(tag: '26.03.17-x')  // explicit override

def call(Map config = [:]) {
    container('git') {
        script {
            sh 'git config --global --add safe.directory "$PWD"'
            if (config.tag?.trim()) {
                env.IMG_TAG = config.tag.trim()
            } else {
                def shortSha = sh(script: 'git rev-parse --short=9 HEAD', returnStdout: true).trim()
                def datePart = new Date().format('yy.MM.dd')
                env.IMG_TAG = "${datePart}-${shortSha}"
            }
            echo "Image tag: ${env.IMG_TAG}"
        }
    }
}
