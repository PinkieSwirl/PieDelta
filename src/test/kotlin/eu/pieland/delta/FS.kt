package eu.pieland.delta

import com.google.common.jimfs.Configuration
import com.google.common.jimfs.Jimfs
import java.nio.file.FileSystem

internal enum class FS(private val configuration: Configuration) {
    UNIX(Configuration.unix()),
    OSX(Configuration.osX()),
    WIN(Configuration.windows()), ;

    fun createFileSystem(): FileSystem = Jimfs.newFileSystem(configuration)
}
