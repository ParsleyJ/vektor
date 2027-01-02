package planted

import android.content.Context
import android.util.Log
import java.util.Date

public actual fun platform(name: String, twice: Boolean): String = name + twice

public actual val here: String = "android"

public actual typealias Moment = Date

public actual class Reader {
    public actual fun read(from: String): String = from
}

public fun service(context: Context): Any? {
    Log.i("tag", context.packageName)
    println(message = useReader(Reader())) // NamedCallArguments
    return context.getSystemService(Context.ALARM_SERVICE) as String? // UnsafeAs
}
