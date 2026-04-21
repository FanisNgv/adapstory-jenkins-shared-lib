// podTemplate.groovy
// Generates Kubernetes pod YAML with only the required containers.
// All container configs (images, resources, env, volumes) in one place.
//
// Usage:
//   adapstoryPodTemplate(containers: ['maven', 'kaniko', 'trivy', 'git', 'dind']) { ... }
//   adapstoryPodTemplate(containers: ['node', 'kaniko', 'trivy', 'git']) { ... }
//   adapstoryPodTemplate(containers: ['kaniko', 'trivy', 'git'], label: 'my-pod') { ... }

import ru.adapstory.jenkins.Constants

def call(Map config = [:], Closure body) {
    def containers = config.containers ?: ['maven', 'kaniko', 'trivy', 'git', 'dind']
    def label = config.label ?: "adapstory-${UUID.randomUUID().toString().take(8)}"
    def resourceProfile = config.resourceProfile ?: 'light'

    def yaml = buildPodYaml(containers, resourceProfile)

    podTemplate(yaml: yaml, label: label) {
        node(label) {
            body()
        }
    }
}

private String buildPodYaml(List containers, String resourceProfile) {
    def proxyEnv = """
    - name: HTTPS_PROXY
      value: "${Constants.FORWARD_PROXY}"
    - name: HTTP_PROXY
      value: "${Constants.FORWARD_PROXY}"
    - name: NO_PROXY
      value: "${Constants.NO_PROXY}\""""

    def containerDefs = []
    def volumes = []
    def needsDockerConfig = false
    def needsDockerhubAuth = false
    def needsM2Cache = false
    def needsDindStorage = false
    def needsNpmCache = false
    def needsUvCache = false

    for (c in containers) {
        switch (c) {
            case 'maven':
                needsM2Cache = true
                needsDockerhubAuth = true
                containerDefs << """
  - name: maven
    image: ${Constants.IMG_MAVEN}
    command: ["sleep"]
    args: ["infinity"]
    resources:
      requests: { cpu: "100m", memory: "256Mi" }
      limits:   { cpu: "2", memory: "4Gi" }
    env:
    - name: DOCKER_HOST
      value: "tcp://localhost:2375"
    - name: TESTCONTAINERS_RYUK_DISABLED
      value: "true"
${proxyEnv}
    - name: MAVEN_OPTS
      value: "-XX:MaxRAMPercentage=75.0"
    volumeMounts:
    - name: m2-cache
      mountPath: /root/.m2/repository
    - name: dockerhub-auth
      mountPath: /root/.docker
      readOnly: true"""
                break

            case 'kaniko':
                needsDockerConfig = true
                def kanikoMemLimit = (resourceProfile == 'heavy') ? '16Gi' : '2Gi'
                def kanikoCpuLimit = (resourceProfile == 'heavy') ? '2' : '1'
                containerDefs << """
  - name: kaniko
    image: ${Constants.IMG_KANIKO}
    command: ["sleep"]
    args: ["infinity"]
    resources:
      requests: { cpu: "50m", memory: "64Mi" }
      limits:   { cpu: "${kanikoCpuLimit}", memory: "${kanikoMemLimit}" }
    env:
${proxyEnv}
    volumeMounts:
    - name: docker-config
      mountPath: /kaniko/.docker"""
                break

            case 'trivy':
                needsDockerConfig = true
                containerDefs << """
  - name: trivy
    image: ${Constants.IMG_TRIVY}
    command: ["sleep"]
    args: ["infinity"]
    resources:
      requests: { cpu: "50m", memory: "64Mi" }
      limits:   { cpu: "1", memory: "1Gi" }
    env:
    - name: TRIVY_SERVER_URL
      value: "${Constants.TRIVY_SERVER}"
    - name: DOCKER_CONFIG
      value: "/home/trivy/.docker"
    volumeMounts:
    - name: docker-config
      mountPath: /home/trivy/.docker"""
                break

            case 'git':
                needsDockerConfig = true
                containerDefs << """
  - name: git
    image: ${Constants.IMG_GIT}
    command: ["sleep"]
    args: ["infinity"]
    env:
    - name: DOCKER_CONFIG
      value: "/home/git/.docker"
    volumeMounts:
    - name: docker-config
      mountPath: /home/git/.docker"""
                break

            case 'dind':
                needsDindStorage = true
                needsDockerhubAuth = true
                containerDefs << """
  - name: dind
    image: ${Constants.IMG_DIND}
    securityContext:
      privileged: true
    env:
    - name: DOCKER_TLS_CERTDIR
      value: ""
    command: ["sh", "-c"]
    args:
    - |
      mkdir -p /root/.docker /etc/docker
      cp /dockerhub-auth/config.json /root/.docker/config.json
      cat > /etc/docker/daemon.json << 'DAEMON'
      {
        "registry-mirrors": ["https://harbor.adapstory.com/v2/dockerhub-cache"],
        "insecure-registries": ["harbor.adapstory.com"]
      }
      DAEMON
      dockerd-entrypoint.sh &
      sleep 8
      docker pull postgres:16-alpine &
      docker pull redis:7-alpine &
      docker pull testcontainers/ryuk:0.11.0 &
      wait
    volumeMounts:
    - name: dind-storage
      mountPath: /var/lib/docker
    - name: dockerhub-auth
      mountPath: /dockerhub-auth
      readOnly: true
    resources:
      requests: { cpu: "100m", memory: "256Mi" }
      limits:   { cpu: "2", memory: "2Gi" }"""
                break

            case 'python':
                needsUvCache = true
                containerDefs << """
  - name: python
    image: python:3.12-slim
    command: ["sleep"]
    args: ["infinity"]
    resources:
      requests: { cpu: "200m", memory: "512Mi" }
      limits:   { cpu: "2", memory: "4Gi" }
    env:
${proxyEnv}
    - name: UV_INDEX_URL
      value: "http://nexus.nexus.svc:8081/repository/pypi-group/simple"
    - name: UV_CACHE_DIR
      value: "/uv-cache"
    volumeMounts:
    - name: uv-cache
      mountPath: /uv-cache"""
                break

            case 'node':
                needsNpmCache = true
                containerDefs << """
  - name: node
    image: ${Constants.IMG_NODE}
    command: ["sleep"]
    args: ["infinity"]
    resources:
      requests: { cpu: "200m", memory: "512Mi" }
      limits:   { cpu: "2", memory: "4Gi" }
    env:
${proxyEnv}
    - name: npm_config_cache
      value: "/npm-cache"
    volumeMounts:
    - name: npm-cache
      mountPath: /npm-cache"""
                break

            case 'argocd':
                containerDefs << """
  - name: argocd
    image: ${Constants.IMG_ARGOCD}
    command: ["sleep"]
    args: ["infinity"]
    resources:
      requests: { cpu: "50m", memory: "64Mi" }
      limits:   { cpu: "200m", memory: "256Mi" }
    env:
    - name: ARGOCD_SERVER
      value: "argocd-server.argocd.svc.cluster.local"
    - name: ARGOCD_OPTS
      value: "--grpc-web --plaintext\""""
                break
        }
    }

    // Build volumes
    if (needsDockerConfig) {
        volumes << """
  - name: docker-config
    projected:
      sources:
      - secret:
          name: all-registries-docker-config
          items:
          - key: .dockerconfigjson
            path: config.json"""
    }
    if (needsDockerhubAuth) {
        volumes << """
  - name: dockerhub-auth
    secret:
      secretName: dockerhub-auth
      items:
      - key: .dockerconfigjson
        path: config.json"""
    }
    if (needsM2Cache) {
        volumes << """
  - name: m2-cache
    persistentVolumeClaim:
      claimName: maven-repo-cache"""
    }
    if (needsDindStorage) {
        volumes << """
  - name: dind-storage
    persistentVolumeClaim:
      claimName: dind-docker-cache"""
    }
    if (needsNpmCache) {
        volumes << """
  - name: npm-cache
    persistentVolumeClaim:
      claimName: npm-cache-shared"""
    }
    if (needsUvCache) {
        volumes << """
  - name: uv-cache
    emptyDir: {}"""
    }

    return """apiVersion: v1
kind: Pod
spec:
  containers:${containerDefs.join('')}
  volumes:${volumes.join('')}
"""
}
