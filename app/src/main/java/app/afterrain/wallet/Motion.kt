package app.afterrain.wallet
import kotlin.math.*

// Motion math with no Android dependencies, so checks/Test.kt can run it on a plain JVM.

// A spring described the way Apple's design talks do it: damping ratio and response in seconds.
// It is solved in closed form (frame rate independent) and can start from any position and
// velocity, so a running transition can be redirected without a jump.
class Spring(private val from:Float,private val to:Float,private val velocity:Float,response:Float=.32f,private val damping:Float=1f){
    private val w=(2*PI/response).toFloat()
    private val x=from-to
    private val wd=w*sqrt(max(0f,1f-damping*damping))
    private val critical=damping>=1f
    private val b=if(critical)velocity+w*x else (velocity+damping*w*x)/wd
    fun value(t:Float):Float=to+if(critical)(x+b*t)*exp(-w*t) else exp(-damping*w*t)*(x*cos(wd*t)+b*sin(wd*t))
    fun speed(t:Float):Float=if(critical)(velocity-w*b*t)*exp(-w*t)
        else exp(-damping*w*t)*((b*wd-damping*w*x)*cos(wd*t)-(x*wd+damping*w*b)*sin(wd*t))
    // Seconds until the remaining distance stays below the tolerance.
    fun settle(tolerance:Float):Float{
        if(abs(x)<=tolerance&&abs(velocity)<=tolerance*w)return 0f
        var t=1f/w
        while(t<1.2f){
            val bound=if(critical)(abs(x)+abs(b)*t)*exp(-w*t) else hypot(x,b)*exp(-damping*w*t)
            if(bound<tolerance)break
            t+=.004f
        }
        return t
    }
}

// Where a released finger would coast to, using Apple's exponential deceleration.
fun project(velocity:Float,rate:Float=.99f)=velocity/1000f*rate/(1f-rate)

// Progressive resistance past a boundary. Never exceeds `limit`.
fun rubber(over:Float,limit:Float)=if(limit<=0f)0f else over*limit*.55f/(limit+.55f*abs(over))

// Inverse of rubber(), used when a finger catches content that is already stretched.
fun unrubber(shown:Float,limit:Float):Float{
    val y=shown.coerceIn(-limit*.98f,limit*.98f)
    return if(limit<=0f)0f else y*limit/(.55f*(limit-abs(y)))
}
