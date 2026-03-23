// dockerMirrorGhcr.groovy
// Copies image from Harbor to GHCR using crane. Always non-blocking (catchError).
//
// Usage:
//   dockerMirrorGhcr(image: 'identity', tag: env.IMG_TAG)

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    def image = config.image ?: error("dockerMirrorGhcr: 'image' is required")
    def tag = config.tag ?: env.IMG_TAG

    def harborImage = "${Constants.HARBOR_REGISTRY}/${image}:${tag}"
    def ghcrImage = "${Constants.GHCR_REGISTRY}/${image}:${tag}"

    container('git') {
        catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') {
            sh """
                wget -qO- https://github.com/google/go-containerregistry/releases/download/${Constants.VER_CRANE}/go-containerregistry_Linux_x86_64.tar.gz | tar xz -C /tmp crane
                /tmp/crane copy ${harborImage} ${ghcrImage}
            """
        }
    }
}
