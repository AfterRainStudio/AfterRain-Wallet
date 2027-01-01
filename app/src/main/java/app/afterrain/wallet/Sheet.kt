package app.afterrain.wallet

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.*
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.LinearInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.*
import kotlin.math.*

// A bottom sheet on a single path: it rises from the bottom edge and leaves the same way,
// whether a button, the back key or a finger moves it.
class Sheet(private val host:MainActivity):Dialog(host,
    if(host.dark)android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar){
    var closing=false
        private set
    // True when a swipe or a tap outside would lose something the user entered.
    var dirty:()->Boolean={false}
    private var motion:ValueAnimator?=null
    private var speed=0f
    private val shade=View(host).apply{setBackgroundColor(if(host.dark)0x99000000.toInt() else 0x6b000000);alpha=0f}
    private lateinit var panel:LinearLayout
    private var list:ScrollView?=null
    private val slop=ViewConfiguration.get(host).scaledTouchSlop

    fun present(body:LinearLayout,scroll:ScrollView){
        panel=body;list=scroll
        val frame=Frame()
        val side=host.dp(16)
        val radius=host.dp(22).toFloat()
        body.background=GradientDrawable().apply{
            setColor(host.group);cornerRadii=floatArrayOf(radius,radius,radius,radius,0f,0f,0f,0f)
        }
        body.setPadding(side,host.dp(6),side,side)
        window!!.apply{
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setWindowAnimations(0)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
            if(!host.dark)decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            statusBarColor=Color.TRANSPARENT;navigationBarColor=host.group
            if(Build.VERSION.SDK_INT>=30){
                setDecorFitsSystemWindows(false)
                frame.setOnApplyWindowInsetsListener{v,insets->
                    val bars=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    val keyboard=insets.getInsets(WindowInsets.Type.ime()).bottom
                    v.setPadding(bars.left,bars.top,bars.right,keyboard)
                    // The sheet itself reaches under the navigation bar; only its content keeps clear of it.
                    body.setPadding(side,host.dp(6),side,side+if(keyboard>0)0 else bars.bottom)
                    insets
                }
            }
        }
        frame.addView(shade,FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT))
        frame.addView(body,FrameLayout.LayoutParams(min(host.resources.displayMetrics.widthPixels,host.dp(540)),
            WRAP_CONTENT,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply{topMargin=host.dp(10)})
        setContentView(frame)
        if(ValueAnimator.areAnimatorsEnabled()){
            body.alpha=0f
            body.addOnLayoutChangeListener(object:View.OnLayoutChangeListener{
                override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,orr:Int,ob:Int){
                    if(b<=t)return
                    v.removeOnLayoutChangeListener(this)
                    v.alpha=1f
                    if(closing)return
                    place((b-t).toFloat())
                    move(0f,0f,.34f,1f)
                }
            })
        }else shade.alpha=1f
        show()
        window!!.setLayout(MATCH_PARENT,MATCH_PARENT)
    }

    private fun place(y:Float){
        panel.translationY=y
        shade.alpha=(1f-y/panel.height.coerceAtLeast(1)).coerceIn(0f,1f)
    }
    private fun halt(){
        motion?.let{it.removeAllListeners();it.removeAllUpdateListeners();it.cancel()};motion=null
    }
    private fun move(to:Float,velocity:Float,response:Float,damping:Float,gone:Float=Float.MAX_VALUE,done:()->Unit={}){
        halt()
        val spring=Spring(panel.translationY,to,velocity,response,damping)
        val seconds=spring.settle(.5f)
        val animator=ValueAnimator.ofFloat(0f,1f)
        animator.duration=(seconds*1000).toLong().coerceAtLeast(1)
        animator.interpolator=LinearInterpolator()
        var finished=false
        animator.addUpdateListener{
            if(finished)return@addUpdateListener
            val t=it.animatedFraction*seconds
            val y=spring.value(t)
            place(y);speed=spring.speed(t)
            // Once it is off screen there is nothing left to wait for.
            if(y>=gone){finished=true;panel.post{halt();done()}}
        }
        animator.addListener(object:AnimatorListenerAdapter(){
            override fun onAnimationEnd(animation:Animator){motion=null;speed=0f;if(!finished){finished=true;place(to);done()}}
        })
        motion=animator
        animator.start()
    }

    private fun finishCancel(){if(isShowing)super.cancel()}
    override fun cancel(){
        if(closing)return
        if(!ValueAnimator.areAnimatorsEnabled()||!::panel.isInitialized||panel.height==0){super.cancel();return}
        closing=true
        // The wallet behind is usable again as soon as the sheet starts to leave.
        window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        host.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(panel.windowToken,0)
        if(host.active===this){host.draft=null}
        val height=panel.height.toFloat()
        move(height*1.25f,max(0f,speed),.42f,1f,height){finishCancel()}
    }
    override fun dismiss(){
        halt()
        super.dismiss()
    }

    // A swipe or an outside tap asks before throwing away edits.
    private fun leave(velocity:Float){
        if(!dirty()){speed=velocity;cancel();return}
        if(panel.translationY!=0f)move(0f,velocity,.34f,1f)
        AlertDialog.Builder(context).setTitle("放弃这次修改？")
            .setNegativeButton("继续编辑",null)
            .setPositiveButton("放弃修改"){_,_->cancel()}.show()
    }

    private inner class Frame:FrameLayout(host){
        private var x0=0f
        private var y0=0f
        private var origin=0f
        private var grabbed=0f
        private var dragging=false
        private var outside=false
        private var handle=false
        private var tracker:VelocityTracker?=null

        private fun begin(e:MotionEvent){
            x0=e.x;y0=e.y;dragging=false
            val top=panel.top+panel.translationY
            outside=e.y<top||e.x<panel.left||e.x>panel.right
            handle=!outside&&e.y-top<host.dp(70)
            tracker?.recycle();tracker=VelocityTracker.obtain();tracker?.addMovement(e)
        }
        // Downward drags move the sheet, unless the list inside still has somewhere to scroll back to.
        private fun claim(e:MotionEvent):Boolean{
            if(outside||closing||host.saving)return false
            val dy=e.y-y0
            if(dy<=slop||dy<=abs(e.x-x0))return false
            if(!handle&&(list?.scrollY?:0)>0)return false
            halt()
            grabbed=panel.translationY
            origin=e.y-grabbed
            return true
        }
        override fun onInterceptTouchEvent(e:MotionEvent):Boolean{
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->begin(e)
                MotionEvent.ACTION_MOVE->{
                    tracker?.addMovement(e)
                    if(!dragging)dragging=claim(e)
                    return dragging
                }
            }
            return false
        }
        override fun onTouchEvent(e:MotionEvent):Boolean{
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->if(tracker==null)begin(e)
                MotionEvent.ACTION_MOVE->{
                    tracker?.addMovement(e)
                    if(!dragging)dragging=claim(e)
                    if(dragging){
                        val y=e.y-origin
                        place(if(y>=0)y else rubber(y,host.dp(40).toFloat()))
                    }
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN->{
                    val moving=tracker?:return true
                    tracker=null
                    val up=e.actionMasked==MotionEvent.ACTION_UP
                    moving.addMovement(e);moving.computeCurrentVelocity(1000)
                    val velocity=moving.yVelocity
                    moving.recycle()
                    if(dragging){
                        dragging=false
                        // A sheet caught on its way up and let go again simply finishes arriving.
                        val pulled=panel.translationY-grabbed
                        val away=up&&velocity> -host.dp(200)&&pulled>host.dp(24)&&panel.translationY+project(velocity)>panel.height*.5f
                        if(away)leave(velocity)
                        else move(0f,if(up)velocity else 0f,.34f,if(up&&velocity< -host.dp(300)).86f else 1f)
                    }else if(outside&&up&&!closing&&!host.saving&&abs(e.x-x0)<=slop&&abs(e.y-y0)<=slop)leave(0f)
                }
            }
            return true
        }
    }
}
