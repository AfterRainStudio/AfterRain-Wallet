package app.afterrain.wallet

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.view.*
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.animation.PathInterpolator
import android.widget.*
import java.time.LocalDate
import kotlin.math.*

// Strong ease-out: movement starts at once and settles gently.
val quick=PathInterpolator(.23f,1f,.32f,1f)

// Touch-down is answered immediately and released softly. Disabled controls stay still.
fun pressScale(view:View,scale:Float=.96f){
    view.setOnTouchListener{v,e->
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->if(v.isEnabled)v.animate().scaleX(scale).scaleY(scale).alpha(.72f).setInterpolator(quick).setDuration(90).start()
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->v.animate().scaleX(1f).scaleY(1f).alpha(1f).setInterpolator(quick).setDuration(220).start()
        }
        false
    }
}

private fun mix(a:Int,b:Int,f:Float)=Color.rgb(
    (Color.red(a)+(Color.red(b)-Color.red(a))*f).roundToInt(),
    (Color.green(a)+(Color.green(b)-Color.green(a))*f).roundToInt(),
    (Color.blue(a)+(Color.blue(b)-Color.blue(a))*f).roundToInt())

// List rows and tiles highlight under the finger instead of shrinking.
fun MainActivity.pressable(color:Int,radius:Int=0):Drawable=StateListDrawable().apply{
    addState(intArrayOf(android.R.attr.state_pressed),rounded(mix(color,fg,.09f),radius))
    addState(intArrayOf(),rounded(color,radius))
    setExitFadeDuration(220)
}

// Actions as rows of one rounded group, divided by inset hairlines.
fun MainActivity.menu(vararg items:Triple<String,Int,()->Unit>):LinearLayout=column().apply{
    background=rounded(field,14);clipToOutline=true
    for((i,item) in items.withIndex()){
        val(label,color,go)=item
        if(i>0)addView(View(context).apply{setBackgroundColor(mix(field,fg,.09f))},
            LinearLayout.LayoutParams(MATCH_PARENT,max(1,dp(1)/2)).apply{leftMargin=dp(16)})
        put(action(label,color,go).apply{
            gravity=Gravity.CENTER_VERTICAL;setPadding(dp(16),0,dp(16),0)
            setOnTouchListener(null);background=pressable(field)
        },dp(52))
    }
}

// One pill that slides to the chosen item.
class Segments(private val host:MainActivity,labels:List<String>,selected:Int,track:Int,pill:Int,
               onPick:(Int)->Unit):FrameLayout(host){
    var selected=selected
        private set
    private val inset=host.dp(3)
    private val thumb=View(host)
    private val items:List<TextView>
    private val cell get()=max(0,(width-2*inset)/items.size)
    init{
        background=host.rounded(track,21)
        thumb.background=host.rounded(pill,18)
        addView(thumb,LayoutParams(0,MATCH_PARENT).apply{setMargins(inset,inset,inset,inset)})
        val row=host.row()
        items=labels.mapIndexed{i,label->
            host.text(label,14,host.sub,true).apply{
                gravity=Gravity.CENTER;maxLines=1;isFocusable=true
                setAutoSizeTextTypeUniformWithConfiguration(10,14,1,2)
                pressScale(this)
                setOnClickListener{
                    if(host.saving||i==this@Segments.selected)return@setOnClickListener
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    select(i);onPick(i)
                }
            }
        }
        for(item in items)row.addView(item,LinearLayout.LayoutParams(0,MATCH_PARENT,1f))
        addView(row,LayoutParams(MATCH_PARENT,MATCH_PARENT).apply{setMargins(inset,0,inset,0)})
        mark()
    }
    private fun mark(){
        for((i,item) in items.withIndex()){
            item.isSelected=i==selected
            item.setTextColor(if(i==selected)host.fg else host.sub)
        }
    }
    fun select(index:Int){
        selected=index;mark()
        thumb.animate().translationX((index*cell).toFloat()).setInterpolator(quick).setDuration(260).start()
    }
    override fun onMeasure(widthSpec:Int,heightSpec:Int){
        thumb.layoutParams.width=max(0,(MeasureSpec.getSize(widthSpec)-2*inset)/items.size)
        super.onMeasure(widthSpec,heightSpec)
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        thumb.translationX=(selected*cell).toFloat()
    }
}

// A white knob on a capsule that turns green.
fun MainActivity.toggle(label:String,on:Boolean,change:(Boolean)->Unit):Switch=Switch(this).apply{
    text=label;textSize=16f;setTextColor(fg);isChecked=on;minHeight=dp(50)
    gravity=Gravity.CENTER_VERTICAL
    setPadding(dp(4),0,dp(4),0)
    fun capsule(color:Int)=rounded(color,14).apply{setSize(dp(56),dp(28))}
    thumbDrawable=InsetDrawable(GradientDrawable().apply{
        shape=GradientDrawable.OVAL;setColor(Color.WHITE);setSize(dp(24),dp(24))
    },dp(2))
    trackDrawable=StateListDrawable().apply{
        addState(intArrayOf(android.R.attr.state_checked),capsule(if(dark)0xff30d158.toInt() else 0xff34c759.toInt()))
        addState(intArrayOf(),capsule(if(dark)0xff48484d.toInt() else 0xffd8d8de.toInt()))
    }
    showText=false;switchMinWidth=dp(56)
    setOnCheckedChangeListener{_,v->change(v)}
}

// Recent entries read as words; older ones keep a full date.
fun dayName(iso:String,today:LocalDate=LocalDate.now()):String{
    val day=runCatching{LocalDate.parse(iso)}.getOrNull()?:return iso
    return when{
        day==today->"今天"
        day==today.minusDays(1)->"昨天"
        day.year==today.year->"${day.monthValue}月${day.dayOfMonth}日"
        else->"${day.year}年${day.monthValue}月${day.dayOfMonth}日"
    }
}
