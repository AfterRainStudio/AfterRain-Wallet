package app.afterrain.wallet

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import java.time.LocalDate

fun MainActivity.depositTile(i:Int):View{
    val c=cards[i]
    val next=c.deposits.filterNot{it.closed}.minByOrNull{it.due}
    val tile=column().apply{
        background=pressable(group,16);setPadding(dp(15),dp(6),dp(12),dp(8))
        isFocusable=true
        setOnClickListener{if(!saving)savings(i)}
    }
    val head=row()
    head.put(text("定期存款",16,fg,true),dp(38),0,1f)
    head.put(text(if(next==null)"查看  ›" else money(c.principal)+"  ›",15,blue,true),dp(38))
    tile.put(head)
    if(next!=null){
        val today=LocalDate.now()
        tile.put(text("${next.due} 到期  ·  ${next.status(today)}",13,if(next.due<=today)blue else sub),dp(24))
    }
    return tile
}

fun MainActivity.savings(i:Int){
    val c=cards[i]
    if(c.deposits.isEmpty()){editDeposit(i,-1);return}
    val today=LocalDate.now()
    sheet("定期存款",content={
        put(label("在存本金  ·  "+c.name))
        put(text(money(c.principal),25,fg,true))
        put(action("＋  添加定存"){editDeposit(i,-1)})
        for((j,t) in c.deposits.withIndex().sortedWith(compareBy({it.value.closed},{it.value.due}))){
            val item=column().apply{
                background=pressable(field,14);setPadding(dp(13),dp(12),dp(13),dp(12))
                setOnClickListener{if(!saving)editDeposit(i,j)}
                isFocusable=true
            }
            val line=row()
            line.put(text(money(t.amount),17,if(t.closed)sub else fg,true),WRAP_CONTENT,0,1f)
            line.put(text(t.status(today)+"  ›",14,if(t.closed)sub else blue,true))
            item.put(line)
            if(t.note.isNotBlank())item.put(text(t.note,15,fg),WRAP_CONTENT,6)
            item.put(text("${t.start}  →  ${t.due}",14,sub),WRAP_CONTENT,5)
            if(t.rate.isNotEmpty()){
                val interest=if(t.closed)null else t.estimate()
                item.put(text("年利率 ${t.rate}%"+(interest?.let{"  ·  预计利息 "+money(it)}?:""),14,sub),WRAP_CONTENT,5)
            }
            put(item,WRAP_CONTENT,10)
        }
        put(label("定存与卡片余额分开记。整月存期按本金 × 年利率 × 月数 ÷ 12 估算单利，实际以银行结算为准。"))
    })
}

data class DepositForm(var amount:String,var rate:String,var note:String,var start:LocalDate,var due:LocalDate)

fun MainActivity.editDeposit(i:Int,j:Int,kept:DepositForm?=null){
    val c=cards[i]
    val old=c.deposits.getOrNull(j)
    val begun=old?.start?:LocalDate.now()
    val first=DepositForm(old?.amount?.toBigDecimal()?.movePointLeft(2)?.toPlainString()?:"",old?.rate?:"",old?.note?:"",
        begun,old?.due?:begun.plusYears(1))
    val f=kept?:first.copy()
    val dialog=EntryDialog(this)
    val amount=bigAmount(f.amount).apply{contentDescription="本金"}
    val rate=plain("选填",f.rate).apply{
        inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        limit(4,2);contentDescription="年利率"
    }
    val note=plain("选填，例如 教育金",f.note)
    val percent=text(" %",16,sub).apply{visibility=if(f.rate.isEmpty())View.GONE else View.VISIBLE}
    val lengths=listOf(3L,6L,12L,24L,36L,60L)
    val names=arrayOf("3 个月","6 个月","1 年","2 年","3 年","5 年","自选到期日")
    var term=lengths.indexOfFirst{f.start.plusMonths(it)==f.due}
    fun value()=text("",16,sub).apply{gravity=Gravity.END or Gravity.CENTER_VERTICAL}
    val begin=value();val duration=value();val end=value()
    fun refresh(){
        begin.text=f.start.toString()
        end.text=f.due.toString()
        duration.text=names.getOrElse(term){"自定义"}+"  ›"
    }
    fun date(day:LocalDate,apply:(LocalDate)->Unit){
        DatePickerDialog(this,{_,y,m,d->apply(LocalDate.of(y,m+1,d));refresh()},day.year,day.monthValue-1,day.dayOfMonth).show()
    }
    fun chooseStart(){date(f.start){f.start=it;if(term>=0)f.due=it.plusMonths(lengths[term])}}
    fun chooseEnd(){date(f.due){f.due=it;term=lengths.indexOfFirst{n->f.start.plusMonths(n)==it}}}
    fun chooseTerm(){
        AlertDialog.Builder(this).setItems(names){_,k->
            if(k==lengths.size)chooseEnd() else{term=k;f.due=f.start.plusMonths(lengths[k]);refresh()}
        }.show()
    }
    fun pickRow(label:String,shown:TextView,go:()->Unit)=formRow(label,shown).apply{
        background=pressable(dialog.tile);isFocusable=true
        setOnClickListener{if(!saving){dialog.blur();go()}}
    }
    amount.onText{f.amount=it;dialog.ready(positive(it))}
    rate.onText{f.rate=it;percent.visibility=if(it.isEmpty())View.GONE else View.VISIBLE}
    note.onText{f.note=it}
    refresh()
    dialog.ready(positive(f.amount))
    fun save(t:Deposit?){
        val records=c.deposits.toMutableList()
        if(t==null)records.removeAt(j) else if(j<0)records.add(t) else records[j]=t
        replace(i,c.copy(deposits=records))
    }
    val face=cardFace(c).apply{elevation=dp(3).toFloat()}
    dialog.reopen={editDeposit(i,j,f)}
    dialog.present(if(old==null)"添加定存" else "编辑定存",{f!=first},{
        require(f.start<=LocalDate.now()){"存入日不能晚于今天"}
        save(Deposit(cents(settled(f.amount)),f.start,f.due,settled(f.rate),f.note.trim(),old?.closed?:false))
    },if(old==null)amount else null,face){
        amountHeader(this@editDeposit,face,amount,text("存入本金 · "+c.name,14,sub).apply{
            gravity=Gravity.CENTER;maxLines=1;ellipsize=TextUtils.TruncateAt.END
        })
        put(tileColumn(dialog.tile).apply{
            put(formRow("年利率",row().apply{gravity=Gravity.END or Gravity.CENTER_VERTICAL;put(rate,dp(50),0,1f);put(percent)}))
            hairline(this)
            put(formRow("备注",note))
        },WRAP_CONTENT,12)
        put(tileColumn(dialog.tile).apply{
            put(pickRow("存入日",begin,::chooseStart));hairline(this)
            put(pickRow("存期",duration,::chooseTerm));hairline(this)
            put(pickRow("到期日",end,::chooseEnd))
        },WRAP_CONTENT,14)
        put(label("仅记录，不自动增减卡片余额。到期后可手动标记取出。"))
        if(old!=null){
            val title=if(old.closed)"恢复为在存" else "标记已取出"
            put(action(title){confirm(title,"按已保存的本金 "+money(old.amount)+" 更改状态，不改余额。未保存的编辑将丢弃。"){save(old.copy(closed=!old.closed))}})
            put(action("删除这笔定存",red){confirm("删除定存记录？","仅删除这条记录，不改余额。"){save(null)}})
        }
    }
}
