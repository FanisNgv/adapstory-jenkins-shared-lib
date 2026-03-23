// dockerBuildPush.groovy
// Builds Docker image with Kaniko and pushes to Harbor (primary registry).
//
// Usage:
//   dockerBuildPush(image: 'identity', tag: env.IMG_TAG)
//   dockerBuildPush(image: 'frontend', tag: env.IMG_TAG, buildArgs: ['APP_NAME=student'])
//   dockerBuildPush(image: 'rag-service', tag: env.IMG_TAG, resourceProfile: 'heavy',
//                   context: 'app/src', dockerfile: 'app/Dockerfile.cuda')

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    def image = config.image ?: error("dockerBuildPush: 'image' is required")
    def tag = config.tag ?: env.IMG_TAG ?: error("dockerBuildPush: 'tag' or env.IMG_TAG required")
    def context = config.context ?: "\${WORKSPACE}/service"
    def dockerfile = config.dockerfile ?: "${context}/Dockerfile"
    def buildArgs = config.buildArgs ?: []
    def resourceProfile = config.resourceProfile ?: 'light'
    def latestTag = config.latestTag ?: 'latest'
    def kanikoContainer = config.kanikoContainer ?: 'kaniko'

    def fullImage = "${Constants.HARBOR_REGISTRY}/${image}"

    container(kanikoContainer) {
        script {
            def flags = "--context=dir://${context}" +
                " --dockerfile=${dockerfile}" +
                " --destination=${fullImage}:${tag}" +
                " --destination=${fullImage}:${latestTag}" +
                " --cache=true" +
                " --cache-repo=${fullImage}/cache" +
                " --use-new-run"

            if (resourceProfile == 'heavy') {
                flags += " --compressed-caching=false"
            } else {
                flags += " --single-snapshot"
            }

            for (arg in buildArgs) {
                flags += " --build-arg=${arg}"
            }

            sh "/kaniko/executor ${flags}"
        }
    }
}
