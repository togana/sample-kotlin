plugins {
	alias(libs.plugins.kotlin.jvm)
	alias(libs.plugins.kotlin.spring)
	alias(libs.plugins.spring.boot)
	alias(libs.plugins.spring.dependency.management)
	alias(libs.plugins.kotlin.jpa)
	alias(libs.plugins.openapi.generator)
}

group = "com.example"
version = "0.0.1-SNAPSHOT"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(25)
	}
}

repositories {
	mavenCentral()
}

dependencyLocking {
	lockAllConfigurations()
}

dependencies {
	implementation(libs.spring.boot.starter.actuator)
	implementation(libs.spring.boot.starter.data.jpa)
	implementation(libs.spring.boot.starter.flyway)
	implementation(libs.spring.boot.starter.validation)
	implementation(libs.spring.boot.starter.webmvc)
	implementation(libs.flyway.database.postgresql)
	implementation(libs.kotlin.reflect)
	implementation(libs.jackson.module.kotlin)
	runtimeOnly(libs.postgresql)
	runtimeOnly(libs.swagger.ui)
	runtimeOnly(libs.webjars.locator.lite)
	testImplementation(libs.spring.boot.starter.actuator.test)
	testImplementation(libs.spring.boot.starter.data.jpa.test)
	testImplementation(libs.spring.boot.starter.flyway.test)
	testImplementation(libs.spring.boot.starter.validation.test)
	testImplementation(libs.spring.boot.starter.webmvc.test)
	testImplementation(libs.spring.boot.testcontainers)
	testImplementation(libs.kotlin.test.junit5)
	testImplementation(libs.testcontainers.junit.jupiter)
	testImplementation(libs.testcontainers.postgresql)
	testRuntimeOnly(libs.junit.platform.launcher)
	developmentOnly(libs.spring.boot.docker.compose)
}

kotlin {
	compilerOptions {
		freeCompilerArgs.addAll("-Xjsr305=strict", "-Xemit-jvm-type-annotations")
	}
	// 生成されたコードも、コンパイルの対象にする
	sourceSets.main {
		kotlin.srcDir(layout.buildDirectory.dir("generated/openapi/src/main/kotlin"))
	}
}

tasks.withType<Test> {
	useJUnitPlatform()
}

openApiGenerate {
	generatorName = "kotlin-spring"
	inputSpec = layout.projectDirectory.file("openapi/openapi.yaml")
	outputDir = layout.buildDirectory.dir("generated/openapi")
	apiPackage = "com.example.todo.api"
	modelPackage = "com.example.todo.api.model"
	// インターフェースと DTO だけを生成する（build.gradle.kts や例外ハンドラなどは作らない）
	globalProperties = mapOf("apis" to "", "models" to "")
	configOptions = mapOf(
		"useSpringBoot4" to "true",
		"interfaceOnly" to "true",
		"useTags" to "true",
		"skipDefaultInterface" to "true",
		"documentationProvider" to "none",
		"annotationLibrary" to "none",
		// 7.24.0 で増えたオプション。指定しないと警告が出るので、以前と同じ生成結果（false）を明示する
		"generateJsonIncludeAnnotations" to "false",
		"generateJsonSetterNullsAnnotations" to "false",
	)
	// ProblemDetail は生成せず、Spring の ProblemDetail を使う
	schemaMappings = mapOf("ProblemDetail" to "org.springframework.http.ProblemDetail")
	// date-time を、エンティティと同じ Instant にする
	typeMappings = mapOf("DateTime" to "java.time.Instant")
}

tasks.compileKotlin {
	dependsOn(tasks.openApiGenerate)
}

// Swagger UI で表示するために、openapi.yaml を static/ にコピーして jar に含める
tasks.processResources {
	from("openapi/openapi.yaml") {
		into("static")
	}
}
