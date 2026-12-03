import java.io.ByteArrayOutputStream
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

abstract class ReleaseSigningCheckTask @Inject constructor(
    private val execOperations: ExecOperations,
) : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkSigner: RegularFileProperty

    @get:Input
    abstract val expectedCertificateSha256: Property<String>

    @TaskAction
    fun verify() {
        val output = ByteArrayOutputStream()
        val result = execOperations.exec {
            commandLine(apkSigner.get().asFile, "verify", "--verbose", "--print-certs", apkFile.get().asFile)
            standardOutput = output
            errorOutput = output
            isIgnoreExitValue = true
        }
        if (result.exitValue != 0) throw GradleException("Release APK signature verification failed.")
        if (!releaseSignerMatches(output.toString(Charsets.UTF_8.name()), expectedCertificateSha256.get())) {
            throw GradleException("Release APK signer does not match the authorized certificate.")
        }
    }
}

internal fun releaseSignerMatches(report: String, expectedCertificateSha256: String): Boolean {
    val hashes = Regex("(?im)^.*certificate SHA-256 digest:\\s*([0-9a-f]{64})\\s*$")
        .findAll(report).map { it.groupValues[1].lowercase() }.toSet()
    val signerCount = Regex("(?m)^Number of signers:\\s*(\\d+)\\s*$")
        .find(report)?.groupValues?.get(1)?.toIntOrNull()
    return signerCount == 1 && hashes == setOf(expectedCertificateSha256)
}
