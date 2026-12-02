import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

abstract class MarkProfileRunTask : DefaultTask() {
    @get:OutputFile
    abstract val markerFile: RegularFileProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun mark() {
        val marker = markerFile.get().asFile
        marker.parentFile.mkdirs()
        marker.writeText("Profile test run started")
    }
}
