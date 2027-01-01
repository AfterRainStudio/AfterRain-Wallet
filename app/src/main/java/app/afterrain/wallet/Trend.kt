package app.afterrain.wallet

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import java.time.LocalDate
import kotlin.math.*

// Eight day boundaries joined by straight segments, so that no peak or dip is invented.
// Holding, or sliding sideways, reads one point; letting go returns to today.
class TrendChart(private val host:MainActivity,private val values:LongArray,private val today:LocalDate,
                 private val ink:Int,private val onPick:(Int?)->Unit):View(host){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    private val lo=values.min()
    private val hi=values.max()
    private val ticks=if(lo==hi)listOf(lo) else listOf(hi,lo+(hi-lo)/2,lo).distinct()
    private val labels=axisLabels(ticks)
    private val unit=host.resources.displayMetrics.density
    private val small=TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,11f,host.resources.displayMetrics)
    private val slop=ViewConfiguration.get(host).scaledTouchSlop
    private var picked=-1
    private var downX=0f
    private var downY=0f
    private var lastX=0f
    private var scrubbing=false
    private var given=false
    private val hold=Runnable{start(lastX)}

    init{contentDescription="近七天净资产走势，七天前 "+money(values.first())+"，现在 "+money(values.last())}

    private fun plotLeft()=6f*unit
    private fun plotRight():Float{
        paint.textSize=small
        return width-labels.maxOf{paint.measureText(it)}-10f*unit
    }
    private fun plotTop()=12f*unit
    private fun plotBottom()=height-small*2.1f
    private fun px(i:Int)=plotLeft()+(plotRight()-plotLeft())*i/7f
    // A flat week is a level line through the middle.
    private fun py(v:Long)=if(lo==hi)(plotTop()+plotBottom())/2 else plotBottom()-(plotBottom()-plotTop())*((v-lo).toFloat()/(hi-lo).toFloat())

    override fun onDraw(canvas:Canvas){
        val left=plotLeft();val right=plotRight()
        paint.textSize=small
        for((i,tick) in ticks.withIndex()){
            val y=py(tick)
            paint.style=Paint.Style.STROKE;paint.strokeWidth=max(1f,unit*.5f);paint.color=if(host.dark)0x24ffffff else 0x1c000000
            canvas.drawLine(left,y,right,y,paint)
            paint.style=Paint.Style.FILL;paint.color=host.sub;paint.textAlign=Paint.Align.RIGHT
            canvas.drawText(labels[i],width.toFloat(),y+small*.35f,paint)
        }
        if(lo<0&&hi>0){
            paint.style=Paint.Style.STROKE;paint.strokeWidth=unit;paint.color=if(host.dark)0x66ffffff else 0x55000000
            canvas.drawLine(left,py(0),right,py(0),paint)
        }
        paint.style=Paint.Style.FILL;paint.color=host.sub
        for((i,align) in listOf(0 to Paint.Align.LEFT,3 to Paint.Align.CENTER,7 to Paint.Align.RIGHT)){
            val day=today.minusDays((7-i).toLong())
            paint.textAlign=align
            canvas.drawText(if(i==7)"今天" else "${day.monthValue}/${day.dayOfMonth}",px(i),height-small*.4f,paint)
        }
        path.rewind()
        for((i,v) in values.withIndex()){if(i==0)path.moveTo(px(i),py(v)) else path.lineTo(px(i),py(v))}
        paint.style=Paint.Style.STROKE;paint.strokeWidth=2.2f*unit;paint.color=ink
        paint.strokeCap=Paint.Cap.ROUND;paint.strokeJoin=Paint.Join.ROUND
        canvas.drawPath(path,paint)
        paint.style=Paint.Style.FILL
        if(picked<0)canvas.drawCircle(px(7),py(values[7]),3.5f*unit,paint) else{
            val x=px(picked);val y=py(values[picked])
            paint.color=host.sub;paint.strokeWidth=unit
            canvas.drawLine(x,plotTop()-6f*unit,x,plotBottom()+6f*unit,paint)
            paint.color=host.group;canvas.drawCircle(x,y,7f*unit,paint)
            paint.color=ink;canvas.drawCircle(x,y,5f*unit,paint)
        }
    }

    private fun choose(x:Float){
        val i=((x-plotLeft())/(plotRight()-plotLeft()).coerceAtLeast(1f)*7).roundToInt().coerceIn(0,7)
        if(i==picked)return
        picked=i
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onPick(i);invalidate()
    }
    private fun start(x:Float){
        removeCallbacks(hold)
        scrubbing=true
        // From here on neither the list nor the sheet may take the finger away.
        parent?.requestDisallowInterceptTouchEvent(true)
        choose(x)
    }
    private fun finish(){
        removeCallbacks(hold)
        scrubbing=false
        if(picked>=0){picked=-1;onPick(null);invalidate()}
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{
                downX=e.x;downY=e.y;lastX=e.x;given=false;scrubbing=false
                postDelayed(hold,130)
            }
            MotionEvent.ACTION_MOVE->{
                lastX=e.x
                if(scrubbing)choose(e.x) else if(!given){
                    val dx=abs(e.x-downX);val dy=abs(e.y-downY)
                    // Up or down belongs to the list and to pulling the sheet closed.
                    if(dy>slop&&dy>=dx){given=true;removeCallbacks(hold)}
                    else if(dx>slop*.6f&&dx>dy)start(e.x)
                }
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->finish()
        }
        return true
    }
    override fun onDetachedFromWindow(){removeCallbacks(hold);super.onDetachedFromWindow()}
}

fun MainActivity.assetBreakdown(){
    val today=LocalDate.now()
    val t=Totals(cards,today)
    // Same colours as the home screen: a rise is red, a fall is green.
    fun tint(n:Long)=when{n<0->0xff22af65.toInt();n>0->0xffff5045.toInt();else->sub}
    val caption=text("",13,sub)
    val value=text("",34,fg,true).apply{maxLines=1;setAutoSizeTextTypeUniformWithConfiguration(18,34,1,2)}
    val change=text("",14,sub,true).apply{maxLines=1}
    fun show(i:Int?){
        if(i==null){
            caption.text="当前净资产";value.text=money(t.total)
            change.text="今日  "+t.deltaText();change.setTextColor(tint(t.change))
        }else{
            val day=today.minusDays((7-i).toLong())
            caption.text=if(i==7)"今天" else "${day.monthValue}月${day.dayOfMonth}日 日末"
            value.text=money(t.trend[i])
            val d=if(i==0)0L else t.trend[i]-t.trend[i-1]
            change.text=if(i==0)"七天起点" else "当日  "+(if(d>0)"+" else "")+money(d)
            change.setTextColor(tint(d))
        }
    }
    show(null)
    sheet("净资产",content={_->
        setPadding(dp(4),0,dp(4),0)
        put(caption,WRAP_CONTENT,4)
        put(value,dp(44),2)
        put(change,dp(22))
        if(cards.isEmpty()){
            put(column().apply{
                background=rounded(field,14);gravity=Gravity.CENTER;setPadding(dp(16),dp(24),dp(16),dp(24))
                put(text("还没有卡片",17,fg,true).apply{gravity=Gravity.CENTER})
                put(text("添加卡片并记账后，这里会显示近七天变化。",14,sub).apply{gravity=Gravity.CENTER},WRAP_CONTENT,8)
            },WRAP_CONTENT,14)
        }else{
            put(label("近 7 天 · 估算"))
            put(TrendChart(this@assetBreakdown,t.trend,today,tint(t.change),::show),dp(180))
            if(!t.synced)put(text("近 7 天暂无同步余额的流水",13,sub).apply{gravity=Gravity.CENTER},WRAP_CONTENT,4)
        }
        put(label("历史金额按同步余额的流水推算，未还原手动调余额和定存变动。"))
        for((name,n) in listOf("流动资金" to t.cash,"在存本金" to t.fixed,"净资产" to t.total)){
            put(row().apply{put(text(name,15,sub),dp(46),0,1f);put(text(money(n),18,fg,true))})
        }
        put(label("卡片余额请勿重复计入定存。"))
    })
}
