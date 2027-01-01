package app.afterrain.wallet

import android.animation.ValueAnimator
import android.app.Dialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.*
import android.view.ViewGroup.LayoutParams.*
import android.view.animation.PathInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.*
import kotlin.math.*

// The full-screen page behind 记一笔, 定存 and 卡片: round × and ✓, a centred title,
// scrolling content and, for an entry, a floating tool capsule above the keyboard.
class EntryDialog(private val host:MainActivity):Dialog(host,if(host.dark)android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar){
    var closing=false
        private set
    private var speed=0f
    private var preview:View?=null
    private var motion:ValueAnimator?=null
    override fun dismiss(){
        motion?.removeAllUpdateListeners();motion?.cancel();motion=null
        super.dismiss()
    }
    private fun runMotion(ms:Long,step:(Float)->Unit){
        motion?.cancel()
        val animator=ValueAnimator.ofFloat(0f,1f)
        motion=animator
        animator.duration=ms
        animator.interpolator=android.view.animation.LinearInterpolator()
        animator.addUpdateListener{step(it.animatedFraction)}
        animator.start()
    }
    // Opens the same page again with what was typed, after rotation or a light/dark switch.
    var reopen:(()->Unit)?=null
    private val pageColor=if(host.dark)0xff141416.toInt() else Color.WHITE
    val tile=if(host.dark)0xff232326.toInt() else 0xfff2f2f7.toInt()
    private val root=FrameLayout(host).apply{isFocusableInTouchMode=true}
    private val panel=host.column()
    private val shade=View(host).apply{setBackgroundColor(0x33000000);alpha=0f}
    val dock=host.row()
    private val done=host.action("",host.fg){}
    private var editor:EditText?=null
    private fun circle(check:Boolean,fill:Int,ink:Int,edge:Int)=LayerDrawable(arrayOf<Drawable>(
        GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(fill);setStroke(max(1,host.dp(1)/2),edge)},
        Glyph(check,ink,host.resources.displayMetrics.density)))
    private val edge=if(host.dark)0x40ffffff else 0x24000000
    fun ready(enabled:Boolean){
        done.isEnabled=enabled
        done.background=if(enabled)circle(true,host.blue,Color.WHITE,host.blue)
            else circle(true,tile,if(host.dark)0x59ffffff else 0x47000000,edge)
    }
    // Puts the keyboard away, for a date picker or the album.
    fun blur(){
        root.requestFocus()
        host.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(panel.windowToken,0)
    }
    private fun keyboard(){
        val field=editor?:return
        if(!isShowing||closing||!field.hasFocus())return
        host.getSystemService(InputMethodManager::class.java).showSoftInput(field,InputMethodManager.SHOW_IMPLICIT)
    }
    fun present(title:String,changed:()->Boolean,submit:()->Unit,focus:EditText?=null,preview:View?=null,content:LinearLayout.()->Unit){
        host.active?.dismiss()
        host.active=this
        setOnDismissListener{if(host.active===this){host.active=null;host.draft=null}}
        val dialog=this
        this.preview=preview
        window!!.apply{
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setWindowAnimations(0)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            if(!host.dark)decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            statusBarColor=Color.TRANSPARENT;navigationBarColor=pageColor
            if(Build.VERSION.SDK_INT>=30){
                setDecorFitsSystemWindows(false)
                root.setOnApplyWindowInsetsListener{v,insets->
                    val bars=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    val keys=insets.getInsets(WindowInsets.Type.ime()).bottom
                    v.setPadding(bars.left,bars.top,bars.right,keys)
                    // The page reaches under the navigation bar; only its content keeps clear of it.
                    panel.setPadding(0,host.dp(6),0,if(keys>0)0 else bars.bottom)
                    insets
                }
            }
        }
        with(host){
            root.addView(shade,FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT))
            panel.background=GradientDrawable().apply{
                setColor(pageColor)
                val r=dp(28).toFloat();cornerRadii=floatArrayOf(r,r,r,r,0f,0f,0f,0f)
            }
            panel.setPadding(0,dp(6),0,0)
            val toolbar=row().apply{setPadding(dp(14),dp(4),dp(14),0)}
            toolbar.addView(action("",fg){dialog.cancel()}.apply{
                background=circle(false,if(dark)tile else Color.WHITE,fg,edge);contentDescription="取消"
            },LinearLayout.LayoutParams(dp(44),dp(44)))
            toolbar.put(text(title,17,fg,true).apply{gravity=Gravity.CENTER;dragTitle(this,changed)},dp(54),0,1f)
            done.apply{
                contentDescription="保存"
                setOnClickListener{if(!closing&&!saving)safe(submit)}
            }
            toolbar.addView(done,LinearLayout.LayoutParams(dp(44),dp(44)))
            panel.put(toolbar)
            val list=column().apply{content();setPadding(dp(20),0,dp(20),dp(16))}
            panel.put(ScrollView(host).apply{addView(list);isVerticalScrollBarEnabled=false},0,0,1f)
            if(dock.childCount>0){
                dock.apply{
                    background=rounded(if(dark)0xff29292d.toInt() else Color.WHITE,26).apply{
                        setStroke(1,if(dark)0x36ffffff else 0x19000000)
                    }
                    elevation=dp(3).toFloat()
                    setPadding(dp(4),0,dp(4),0)
                }
                panel.addView(dock,LinearLayout.LayoutParams((resources.displayMetrics.widthPixels-dp(40)).coerceAtMost(dp(326)),dp(48)).apply{
                    gravity=Gravity.CENTER_HORIZONTAL;topMargin=dp(6);bottomMargin=dp(10)
                })
            }
            root.addView(panel,FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT,Gravity.TOP).apply{topMargin=dp(7)})
        }
        setContentView(root)
        val animate=ValueAnimator.areAnimatorsEnabled()
        if(animate){
            panel.translationY=host.resources.displayMetrics.heightPixels.toFloat()
            preview?.apply{alpha=0f;scaleX=.68f;scaleY=.68f}
        }
        editor=focus
        if(focus!=null)focus.requestFocus() else root.requestFocus()
        show()
        window!!.setLayout(MATCH_PARENT,MATCH_PARENT)
        panel.post{
            if(closing||!isShowing)return@post
            if(animate){
                val ease=PathInterpolator(.19f,.84f,.23f,1f)
                val travel=panel.translationY
                runMotion(355){t->
                    panel.translationY=travel*(1-ease.getInterpolation(t))
                    shade.alpha=(t*1.65f).coerceAtMost(1f)
                    val reveal=ease.getInterpolation((t*1.38f).coerceAtMost(1f))
                    preview?.apply{alpha=reveal;scaleX=.68f+.32f*reveal;scaleY=scaleX}
                }
            }else shade.alpha=1f
            panel.postDelayed({keyboard()},if(animate)120L else 0L)
        }
    }
    private fun place(y:Float){
        panel.translationY=y
        shade.alpha=(1f-y/panel.height.coerceAtLeast(1)).coerceIn(0f,1f)
    }
    // Springs keep the velocity the finger had, so release never stalls or jumps.
    private fun glide(to:Float,velocity:Float,response:Float,gone:Float=Float.MAX_VALUE,done:()->Unit={}){
        val spring=Spring(panel.translationY,to,velocity,response,if(to==0f&&velocity< -host.dp(300)).86f else 1f)
        val seconds=spring.settle(.5f)
        var finished=false
        runMotion((seconds*1000).toLong().coerceAtLeast(1)){f->
            if(finished)return@runMotion
            val t=f*seconds
            val y=spring.value(t)
            place(y);speed=spring.speed(t)
            if(y>=gone){finished=true;panel.post{done()}}
            else if(f>=1f){finished=true;place(to);speed=0f;done()}
        }
    }
    private fun dragTitle(title:View,changed:()->Boolean){
        var origin=0f
        var grabbed=0f
        var engaged=false
        var tracker:VelocityTracker?=null
        val slop=ViewConfiguration.get(host).scaledTouchSlop
        // The title travels with the page, so the finger is measured against the screen.
        fun track(e:MotionEvent){
            val copy=MotionEvent.obtain(e)
            copy.offsetLocation(e.rawX-e.x,e.rawY-e.y)
            tracker?.addMovement(copy);copy.recycle()
        }
        title.setOnTouchListener{_,event->
            if(closing||host.saving)return@setOnTouchListener false
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN->{
                    // A page that is still arriving or settling is caught where it is.
                    motion?.removeAllUpdateListeners();motion?.cancel();motion=null;speed=0f
                    preview?.apply{alpha=1f;scaleX=1f;scaleY=1f}
                    grabbed=panel.translationY
                    engaged=grabbed>.5f
                    origin=event.rawY-grabbed
                    tracker?.recycle();tracker=VelocityTracker.obtain();track(event)
                }
                MotionEvent.ACTION_MOVE->{
                    track(event)
                    var y=event.rawY-origin
                    if(!engaged){
                        if(abs(y)<=slop)return@setOnTouchListener true
                        engaged=true;origin+=slop*sign(y);y=event.rawY-origin
                    }
                    place(if(y>=0)y else rubber(y,host.dp(24).toFloat()))
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                    val up=event.actionMasked==MotionEvent.ACTION_UP
                    track(event);tracker?.computeCurrentVelocity(1000)
                    val velocity=if(up)tracker?.yVelocity?:0f else 0f
                    tracker?.recycle();tracker=null
                    val y=panel.translationY
                    // Only the finger's own pull can close the page, not the distance it still had to arrive.
                    val pulled=y-grabbed
                    val drop=up&&velocity> -host.dp(200)&&
                        (pulled>host.dp(105)||pulled>host.dp(34)&&(velocity>host.dp(820)||y+project(velocity)>panel.height*.5f))
                    if(drop&&!changed()){speed=velocity;cancel();return@setOnTouchListener true}
                    if(y!=0f)glide(0f,velocity,.34f)
                    if(drop){
                        android.app.AlertDialog.Builder(context).setTitle("放弃这次修改？")
                            .setNegativeButton("继续编辑",null)
                            .setPositiveButton("放弃修改"){_,_->cancel()}.show()
                    }
                }
            }
            true
        }
    }
    private fun finishClose(){if(isShowing)super.cancel()}
    override fun cancel(){
        if(closing)return
        closing=true
        if(host.active===this)host.draft=null
        if(!ValueAnimator.areAnimatorsEnabled()||panel.height==0){finishClose();return}
        // The wallet behind is usable again as soon as the page starts to leave.
        window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        host.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(panel.windowToken,0)
        val screen=host.resources.displayMetrics.heightPixels.toFloat()
        // Thrown down: carry the throw off screen. Otherwise use the measured exit curve.
        if(speed>host.dp(300)){glide(screen*1.15f,speed,.38f,screen){finishClose()};return}
        val start=panel.translationY
        val distance=screen-start
        val alpha=shade.alpha
        val ease=PathInterpolator(.32f,.02f,.28f,1f)
        runMotion(305){t->
            val fraction=ease.getInterpolation(t)
            shade.alpha=alpha*(1-fraction)
            panel.translationY=start+distance*fraction
            if(t>=1f)panel.post{finishClose()}
        }
    }
}

// × and ✓ as thin strokes, the same weight at every size.
private class Glyph(private val check:Boolean,color:Int,private val unit:Float):Drawable(){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        this.color=color;style=Paint.Style.STROKE;strokeWidth=1.8f*unit
        strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
    }
    override fun draw(canvas:Canvas){
        val x=bounds.exactCenterX();val y=bounds.exactCenterY()
        if(check)canvas.drawPath(Path().apply{
            moveTo(x-7f*unit,y+.5f*unit);lineTo(x-2f*unit,y+5.5f*unit);lineTo(x+7.5f*unit,y-5f*unit)
        },paint) else{
            val a=6f*unit
            canvas.drawLine(x-a,y-a,x+a,y+a,paint);canvas.drawLine(x+a,y-a,x-a,y+a,paint)
        }
    }
    override fun setAlpha(alpha:Int){paint.alpha=alpha}
    override fun setColorFilter(filter:ColorFilter?){paint.colorFilter=filter}
    @Deprecated("Required by Drawable") override fun getOpacity()=PixelFormat.TRANSLUCENT
}
