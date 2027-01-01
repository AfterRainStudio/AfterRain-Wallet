package app.afterrain.wallet
import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.text.*
import android.util.*
import android.view.*
import android.view.ViewGroup.LayoutParams.*
import android.widget.*
import java.io.*
import java.time.LocalDate
import java.util.concurrent.Executors
import kotlin.math.*

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import app.afterrain.wallet.preview.DeckFaces
import app.afterrain.wallet.preview.WalletScreen

// What the entry page holds, kept outside its views so that rotation does not lose it.
data class EntryForm(var amount:String,var note:String,var date:LocalDate,var sync:Boolean,var plus:Boolean)

class MainActivity:ComponentActivity(){
    val io=Executors.newSingleThreadExecutor()
    val db by lazy{AtomicFile(File(filesDir,"wallet.json"))}
    var cards by mutableStateOf<List<Card>>(emptyList(), referentialEqualityPolicy())
    var generation by mutableIntStateOf(0)
    var savedOrder:List<Int> = emptyList()
    fun ordered()=savedOrder.map{cards[it]}
    fun addCard(){ if(loaded && !saving)edit(Draft()) }
    fun persistOrder(ids:List<Int>){
        if(ids == savedOrder || saving || !loaded)return
        require(ids.sorted()==cards.indices.toList())
        commit(cards,order=ids)
    }

    var saving by mutableStateOf(false)
    var loaded by mutableStateOf(false)
    var failed by mutableStateOf(false)
    private var entrance=false
    fun takeEntrance()=entrance.also{entrance=false}
    companion object{ private var launched=false }
    var active:Dialog?=null
    var draft:Draft?=null
    var exporting=""
    var importIndex=-1

    val pictures=object:LruCache<String,Bitmap>((Runtime.getRuntime().maxMemory()/6).coerceAtMost(48000000).toInt()){
        override fun sizeOf(key:String,value:Bitmap)=value.byteCount
    }
    // GPU copies for the card stack only; forms, cropping and backup keep using the pictures above.
    val deckFaces=DeckFaces(this)
    val dark get()=resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val bg get()=if(dark)Color.BLACK else 0xffefeff4.toInt()
    val fg get()=if(dark)Color.WHITE else 0xff111113.toInt()
    val group get()=if(dark)0xff1c1c1e.toInt() else Color.WHITE
    val sub get()=if(dark)0xffa4a4ac.toInt() else 0xff67676f.toInt()
    val blue get()=if(dark)0xff409cff.toInt() else 0xff0069df.toInt()
    val field get()=if(dark)0xff303034.toInt() else 0xffededf2.toInt()
    val red get()=if(dark)0xffff6961.toInt() else 0xffcd2824.toInt()
    fun dp(v:Int)=(v*resources.displayMetrics.density).roundToInt()
    fun rounded(c:Int,r:Int=16)=GradientDrawable().apply{setColor(c);cornerRadius=dp(r).toFloat()}
    fun text(s:String,size:Int=16,col:Int=fg,bold:Boolean=false)=TextView(this).apply{
        text=s;textSize=size.toFloat();setTextColor(col);gravity=Gravity.CENTER_VERTICAL;includeFontPadding=false
        fontFeatureSettings="tnum"
        if(bold)typeface=Typeface.DEFAULT_BOLD
    }
    fun action(s:String,col:Int=blue,fn:()->Unit)=text(s,17,col,true).apply{
        gravity=Gravity.CENTER;minHeight=dp(48);setPadding(dp(9),0,dp(9),0);isFocusable=true
        pressScale(this)
        setOnClickListener{if(!saving)fn()}
    }
    fun column()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    fun row()=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
    fun LinearLayout.put(v:View,h:Int=WRAP_CONTENT,margin:Int=0,weight:Float=0f){
        addView(v,LinearLayout.LayoutParams(if(orientation==LinearLayout.VERTICAL) MATCH_PARENT else if(weight>0)0 else WRAP_CONTENT,h,weight).apply{topMargin=dp(margin)})
    }
    fun label(s:String)=text(s,14,sub).apply{setPadding(dp(4),dp(12),0,dp(6))}
    fun input(hintText:String,v:String="",numeric:Boolean=false)=EditText(this).apply{
        hint=hintText;setText(v);textSize=16f;setTextColor(fg);setHintTextColor(sub)
        setSingleLine();background=rounded(field,13);setPadding(dp(14),0,dp(14),0);minHeight=dp(50);fontFeatureSettings="tnum"
        if(numeric) inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
    }
    fun toast(s:String){Toast.makeText(this,s,Toast.LENGTH_SHORT).show()}
    fun safe(f:()->Unit){try{f()}catch(e:Exception){toast(e.message?.take(64)?:"请检查输入")}}
    fun configure(){
        window.statusBarColor=Color.TRANSPARENT;window.navigationBarColor=Color.TRANSPARENT
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                (if(dark)0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
        window.setBackgroundDrawable(ColorDrawable(bg))
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state);configure()
        // Play on a real launch (also after the process was killed), not when a live app recreates the activity.
        entrance=state==null||!launched;launched=true
        enableEdgeToEdge()
        setContent { key(generation){ WalletScreen(this@MainActivity) } }
        io.execute{
            try{
                val raw=if(db.baseFile.exists()||File(filesDir,"wallet.json.bak").exists())String(db.readFully(),Charsets.UTF_8) else null
                val data=raw?.let{unpack(it,true)}?:emptyList()
                runOnUiThread{
                    if(isFinishing||isDestroyed)return@runOnUiThread
                    savedOrder=data.indices.toList();cards=data;loaded=true
                    val backup=state==null&&intent?.action=="app.afterrain.wallet.BACKUP"

                    if(backup)farewell()
                }
            }catch(e:Exception){runOnUiThread{toast("未能读取本地卡包，已保留原文件");failed=true}}
        }
    }
    override fun onConfigurationChanged(c:Configuration){
        super.onConfigurationChanged(c);configure()
        val d=draft
        val again=(active as? EntryDialog)?.takeUnless{it.closing}?.reopen
        active?.dismiss()
        if(d!=null)edit(d) else again?.invoke()
    }
    override fun onDestroy(){active?.dismiss();io.shutdown();super.onDestroy()}
    fun commit(next:List<Card>,restore:Boolean=false,order:List<Int>?=null){
        if(saving||(!loaded&&!restore))return
        val structural=restore||next.size!=cards.size
        val slots=order?:if(structural)next.indices.toList() else savedOrder
        saving=true
        io.execute{
            try{
                val bytes=pack(slots.map{next[it]},true).toByteArray()
                require(bytes.size<=32*1024*1024){"卡包已满，请压缩卡面后重试"}
                val out=db.startWrite()
                try{out.write(bytes);db.finishWrite(out)}catch(t:Throwable){db.failWrite(out);throw t}
                runOnUiThread{
                    if(isDestroyed)return@runOnUiThread
                    saving=false;loaded=true;failed=false
                    if(order==null){
                        active?.let{if(it is EntryDialog||it is Sheet)it.cancel() else it.dismiss()}
                        window.decorView.performHapticFeedback(if(Build.VERSION.SDK_INT>=30)HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK)
                    }
                    savedOrder=slots
                    cards=next
                    if(structural)generation++
                }
            }catch(e:Exception){runOnUiThread{
                saving=false
                if(order!=null){cards=ordered();savedOrder=cards.indices.toList();generation++}
                toast("保存失败，原数据已保留")
            }}
        }
    }
    fun replace(i:Int,d:Card){commit(cards.toMutableList().apply{set(i,d)})}
    fun decode(s:String):Bitmap{
        val b=Base64.decode(s.substringAfter(','),Base64.DEFAULT)
        val opt=BitmapFactory.Options().apply{inJustDecodeBounds=true;inSampleSize=1}
        BitmapFactory.decodeByteArray(b,0,b.size,opt)
        require(opt.outWidth>0&&opt.outHeight>0)
        opt.inJustDecodeBounds=false
        while(max(opt.outWidth,opt.outHeight)/opt.inSampleSize>1500)opt.inSampleSize*=2
        return requireNotNull(BitmapFactory.decodeByteArray(b,0,b.size,opt))
    }
    fun image(s:String,v:ImageView){
        v.tag=s
        pictures.get(s)?.let{v.setImageBitmap(it);return}
        io.execute{
            val bmp=runCatching{decode(s)}.getOrNull()?:return@execute
            pictures.put(s,bmp);runOnUiThread{if(v.tag===s)v.setImageBitmap(bmp)}
        }
    }
    fun sheet(title:String,ok:String?=null,content:LinearLayout.(Dialog)->Unit,submit:(()->Unit)?=null):Dialog{
        active?.dismiss()
        val d=Sheet(this)
        active=d
        val body=column()
        body.addView(View(this).apply{background=rounded(if(dark)0xff4a4a50.toInt() else 0xffd1d1d8.toInt(),3)},
            LinearLayout.LayoutParams(dp(36),dp(5)).apply{gravity=Gravity.CENTER_HORIZONTAL;bottomMargin=if(title=="卸载前备份")dp(8) else 0})
        val top=row()
        if(title=="备份与恢复")top.put(View(this).apply{minimumWidth=dp(52)},dp(48))
        else top.put(action("取消"){d.cancel()})
        top.put(text(title,18,fg,true).apply{gravity=Gravity.CENTER},dp(54),0,1f)
        top.put(action(ok?:"完成"){if(submit==null)d.cancel() else safe(submit)})
        if(title!="卸载前备份")body.put(top)
        val list=column()
        list.content(d)
        val scroll=ScrollView(this).apply{addView(list);isVerticalScrollBarEnabled=false}
        body.put(scroll,WRAP_CONTENT,0,1f)
        d.setOnDismissListener{if(active===d){active=null;draft=null}}
        if(submit!=null){
            val untouched=fingerprint(list)
            d.dirty={fingerprint(list)!=untouched}
        }
        d.present(body,scroll)
        return d
    }
    // What a form currently holds, used to notice unsaved edits.
    private fun fingerprint(v:View,out:StringBuilder=StringBuilder()):String{
        if(v is CompoundButton)out.append(v.isChecked)
        else if(v is TextView)out.append(v.text)
        out.append('|')
        if(v is ViewGroup)for(i in 0 until v.childCount)fingerprint(v.getChildAt(i),out)
        return out.toString()
    }
    fun confirm(title:String,info:String,go:()->Unit){
        AlertDialog.Builder(this).setTitle(title).setMessage(info).setNegativeButton("取消",null).setPositiveButton("确认"){_,_->safe(go)}.show()
    }
    fun tools(){
        sheet("备份与恢复",content={d->
            put(text("🐱  要搬家啦？记得带上小账本喵～",16,fg,true).apply{gravity=Gravity.CENTER},WRAP_CONTENT,12)
            put(label("卸载会清除本机的卡片、流水和定存记录。请先把备份存到下载目录或其他安全位置。📦"))
            put(menu(
                Triple("备份全部卡片",blue,{d.dismiss();export("卡包备份.json",pack(ordered()))}),
                Triple("从备份恢复",blue,{d.dismiss();pick(21)})),WRAP_CONTENT,4)
            put(label("🔐 备份文件含余额和交易记录，未加密，请妥善保管。"))
            put(text("🐾  作者 · 雨后天晴    2.0.0",14,sub,true).apply{gravity=Gravity.CENTER},dp(36),12)
            put(action("GitHub · AfterRainStudio") {
                val url = "https://github.com/AfterRainStudio"
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: ActivityNotFoundException) {
                    toast("请在浏览器打开 $url")
                } catch (_: SecurityException) {
                    toast("请在浏览器打开 $url")
                }
            }.apply { textSize=15f }, WRAP_CONTENT)
        })
    }
    fun options(i:Int){
        val card=cards[i]
        sheet("卡片选项",content={d->
            put(menu(
                Triple("编辑卡片",fg,{d.dismiss();edit(Draft(i,card))}),
                Triple("导入流水 · CSV",fg,{d.dismiss();importIndex=i;pick(22)}),
                Triple("导出流水 · CSV",fg,{d.dismiss();export("交易记录.csv",csv(card.log))}),
                Triple("导出卡面",fg,{d.dismiss();export("卡面.jpg",card.src)})),WRAP_CONTENT,4)
            put(menu(Triple("删除卡片",red,{confirm("🐾 确定要告别这张卡吗？","交易记录、定存和卡片资料也会一起删除。舍不得的话，先取消去备份喵 🥺"){commit(savedOrder.filter{it!=i}.map{cards[it]})}})),WRAP_CONTENT,12)
        })
    }
    fun pick(code:Int){
        if(code==20){
            val gallery=Intent(Intent.ACTION_PICK).setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,"image/*")
            val choices=mutableListOf<Intent>()
            if(Build.MANUFACTURER.equals("Xiaomi",true))choices.add(Intent(gallery).setPackage("com.miui.gallery"))
            choices.add(gallery)
            if(Build.VERSION.SDK_INT>=33)choices.add(Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"))
            choices.add(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"))
            for(choice in choices)try{startActivityForResult(choice,20);return}catch(_:ActivityNotFoundException){}catch(_:SecurityException){}
            toast("没有可用的相册");return
        }
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{addCategory(Intent.CATEGORY_OPENABLE);type="*/*"},code)
    }
    fun export(name:String,data:String){
        exporting=data
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
            type=when(name.substringAfterLast('.')){"json"->"application/json";"jpg"->"image/jpeg";else->"text/csv"}
            addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,name)
        },23)
    }
    override fun onActivityResult(code:Int,result:Int,data:Intent?){
        super.onActivityResult(code,result,data)
        val uri=data?.data?:return
        if(result!=RESULT_OK)return
        val pending=if(code==20)draft else null
        pending?.loading=true;pending?.refresh?.invoke()
        val index=importIndex
        val initial=cards
        io.execute{
            try{
                when(code){
                    20->{
                        val b=ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver,uri)){dec,info,_->
                            val size=info.size
                            val f=min(1f,2048f/max(size.width,size.height))
                            dec.setTargetSize(max(1,(size.width*f).toInt()),max(1,(size.height*f).toInt()))
                            dec.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                        runOnUiThread{pending?.takeIf{it===draft}?.let{it.loading=false;it.invalid=false;it.picture=b;it.showName=false;it.preview?.setImageBitmap(b);it.preview?.reset();it.zoomBar?.progress=0;it.refresh?.invoke()}}
                    }
                    23->{
                        val buf=if(exporting.startsWith("data:image/"))Base64.decode(exporting.substringAfter(','),0) else exporting.toByteArray()
                        require(buf.isNotEmpty());requireNotNull(contentResolver.openOutputStream(uri,"wt")).use{it.write(buf)}
                        runOnUiThread{toast("已导出")}
                    }
                    else->{
                        val buf=ByteArrayOutputStream()
                        requireNotNull(contentResolver.openInputStream(uri)).use{stream->
                            val b=ByteArray(8192)
                            while(true){val n=stream.read(b);if(n<0)break;require(buf.size()+n<=32*1024*1024);buf.write(b,0,n)}
                        }
                        val raw=buf.toString("UTF-8")
                        if(code==21){
                            val next=unpack(raw);next.forEach{decode(it.src).recycle()}
                            runOnUiThread{confirm("恢复 ${next.size} 张卡片？","会替换全部卡片与记录。"){commit(next,restore=true)}}
                        }else{
                            val batch=parseCsv(raw)
                            runOnUiThread{if(cards!==initial){toast("卡片已变化，请重新导入")}else if(index in cards.indices){
                                val c=cards[index]
                                fun add(apply:Boolean)=safe{replace(index,c.copy(log=batch.map{it.copy(apply=apply)}+c.log,bal=c.bal+if(apply)batch.sumOf{it.n} else 0L))}
                                AlertDialog.Builder(this).setTitle("导入 ${batch.size} 笔交易").setMessage("净额 "+money(batch.sumOf{it.n})+"。如果余额已包含这些交易，请仅补录。").setNegativeButton("取消",null).setNeutralButton("仅补录"){_,_->add(false)}.setPositiveButton("更新余额"){_,_->add(true)}.show()
                            }}
                        }
                    }
                }
            }catch(e:Exception){runOnUiThread{pending?.loading=false;pending?.refresh?.invoke();toast(if(code==22)"请检查 CSV，首行为 日期,金额,备注" else "文件读取或写入失败，请检查格式与大小")}}
        }
    }
    class Draft(val index:Int=-1,val original:Card?=null){
        var invalid=false
        var loading=false
        var picture:Bitmap?=null
        var showName=original?.printed==false
        var preview:Crop?=null
        var refresh:(()->Unit)?=null
        var baseline:String?=null
        val color=0xff243552.toInt()
        var zoomBar:SeekBar?=null
        var name=original?.name?:""
        var balance=original?.bal?.toBigDecimal()?.movePointLeft(2)?.toPlainString()?:""
        var kind=original?.kind?:"银行卡"
    }
    inner class Crop:ImageView(this@MainActivity){
        var zoom=1f;var x0=0f;var y0=0f;var sx=0f;var sy=0f
        init{scaleType=ScaleType.MATRIX;clipToOutline=true}
        fun reset(){zoom=1f;x0=0f;y0=0f;update()}
        fun update(){
            val b=drawable?:return
            val s=max(width.toFloat()/b.intrinsicWidth,height.toFloat()/b.intrinsicHeight)*zoom
            val w=max(0f,(b.intrinsicWidth*s-width)/2);val h=max(0f,(b.intrinsicHeight*s-height)/2)
            x0=x0.coerceIn(-w,w);y0=y0.coerceIn(-h,h)
            imageMatrix=Matrix().apply{setScale(s,s);postTranslate(x0-w,y0-h)}
        }
        override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int){super.onSizeChanged(w,h,ow,oh);update()}
        override fun onTouchEvent(e:MotionEvent):Boolean{
            if(drawable==null)return false
            if(e.actionMasked==0){parent.requestDisallowInterceptTouchEvent(true);sx=e.x;sy=e.y}
            if(e.actionMasked==2){x0+=e.x-sx;y0+=e.y-sy;sx=e.x;sy=e.y;update()}
            return true
        }
        fun snapshot():Bitmap{
            val b=Bitmap.createBitmap(1296,816,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(b);canvas.drawColor(draft?.color?:Color.BLACK)
            canvas.scale(1296f/width,816f/height);drawable?.let{canvas.concat(imageMatrix);it.draw(canvas)}
            return b
        }
    }
    fun edit(d:Draft){
        val dialog=EntryDialog(this)
        val preview=Crop();d.preview=preview;preview.background=rounded(d.color)
        preview.contentDescription="卡面预览"
        val name=plain("卡片名称",d.name)
        val bal=input("0.00",d.balance,true).apply{
            background=null;gravity=Gravity.END or Gravity.CENTER_VERTICAL;setPadding(dp(8),0,0,0)
            textSize=20f;typeface=Typeface.DEFAULT_BOLD;contentDescription="余额"
        }
        // The name sits on the face as it will on the home screen.
        val named=text("",14,Color.WHITE,true).apply{
            setPadding(dp(14),dp(13),dp(14),0);gravity=Gravity.TOP;maxLines=1;ellipsize=TextUtils.TruncateAt.END
            setShadowLayer(5f,0f,1f,Color.BLACK)
        }
        fun choose(){if(!d.loading){dialog.blur();pick(20)}}
        val prompt=text("从相册选择卡面",15,Color.WHITE,true).apply{gravity=Gravity.CENTER}
        val empty=column().apply{
            gravity=Gravity.CENTER;isFocusable=true
            put(text("＋",32,Color.WHITE).apply{gravity=Gravity.CENTER},dp(44))
            put(prompt,dp(28))
            pressScale(this,.98f)
            setOnClickListener{if(!saving)choose()}
        }
        val change=action("更换卡面"){choose()}.apply{textSize=15f}
        val slider=SeekBar(this).apply{
            max=200;contentDescription="卡面缩放"
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(b:SeekBar,p:Int,u:Boolean){preview.zoom=1f+p/100f;preview.update()}
                override fun onStartTrackingTouch(b:SeekBar){}
                override fun onStopTrackingTouch(b:SeekBar){}
            })
        }
        d.zoomBar=slider
        val adjust=row().apply{
            put(change);put(text("拖动卡面调整位置",13,sub).apply{gravity=Gravity.END or Gravity.CENTER_VERTICAL},dp(48),0,1f)
        }
        fun refresh(){
            val picked=d.picture!=null
            empty.visibility=if(picked)View.GONE else View.VISIBLE
            adjust.visibility=if(picked)View.VISIBLE else View.GONE
            slider.visibility=adjust.visibility
            prompt.text=if(d.loading)"读取中…" else "从相册选择卡面"
            named.visibility=if(d.showName)View.VISIBLE else View.GONE
            named.text=d.name.trim().ifBlank{d.kind}
            dialog.ready(!d.loading&&!d.invalid&&(d.balance.isBlank()||runCatching{cents(settled(d.balance))}.isSuccess))
        }
        d.refresh=::refresh
        name.onText{d.name=it;refresh()};bal.onText{d.balance=it;refresh()}
        if(d.picture!=null)preview.setImageBitmap(d.picture)
        else if(d.original!=null){
            d.picture=pictures.get(d.original.src)?:runCatching{decode(d.original.src)}.getOrNull()
            if(d.picture==null){toast("卡面读取失败，请重新选图");d.invalid=true}
            preview.setImageBitmap(d.picture)
        }
        fun state()=listOf(name.text,bal.text,d.kind,System.identityHashCode(d.picture),preview.zoom,preview.x0,preview.y0).joinToString("|")
        if(d.baseline==null)d.baseline=state()
        refresh()
        dialog.present(if(d.index<0)"添加卡片" else "编辑卡片",{state()!=d.baseline},{
            require(!d.loading&&!d.invalid&&preview.width>0){if(d.invalid)"请重新选择卡面" else "卡面加载中，稍后再保存"}
            val n=cents(settled(bal.text.toString()).ifBlank{"0"})
            val title=name.text.toString().trim().ifBlank{d.kind}
            require(title.length<=40){"名称最多 40 字"}
            val bitmap=preview.snapshot()
            val show=d.showName
            saving=true
            io.execute{
                val buf=ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG,90,buf)
                val src="data:image/jpeg;base64,"+Base64.encodeToString(buf.toByteArray(),Base64.NO_WRAP)
                val card=Card(title,d.kind,n,src,!show,d.original?.log?:emptyList(),d.original?.deposits?:emptyList())
                runOnUiThread{
                    saving=false;pictures.put(src,bitmap)
                    if(d.index<0)commit(listOf(card)+ordered()) else replace(d.index,card)
                }
            }
        }){
            val w=min(resources.displayMetrics.widthPixels,dp(540))-dp(40)
            val face=FrameLayout(context).apply{
                background=rounded(d.color);clipToOutline=true;elevation=dp(3).toFloat()
                addView(preview,FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT))
                addView(named,FrameLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT))
                addView(empty,FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT))
            }
            put(face,(w/1.588f).roundToInt(),8)
            put(adjust,WRAP_CONTENT,2)
            put(slider,dp(34))
            put(tileColumn(dialog.tile).apply{
                put(formRow("名称",name));hairline(this)
                put(formRow("余额（元）",bal,58))
            },WRAP_CONTENT,14)
            put(label("仅供本地记账，请勿上传含完整卡号的照片。"))
        }
        draft=d
    }
    fun transaction(i:Int,j:Int=-1,kept:EntryForm?=null){
        val c=cards[i];val t=c.log.getOrNull(j)
        val first=EntryForm(t?.let{abs(it.n).toBigDecimal().movePointLeft(2).toPlainString()}?:"",t?.note?:"",
            LocalDate.parse(t?.date?:LocalDate.now().toString()),t?.apply?:true,(t?.n?:-1)>0)
        val f=kept?:first.copy()
        val dialog=EntryDialog(this)
        val amount=bigAmount(f.amount).apply{imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_NEXT}
        val note=plain("",f.note).apply{imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_DONE}
        fun dayLabel()=if(f.date==LocalDate.now())"日期" else f.date.toString().takeLast(5).replace("-","/")
        val calendar=action(dayLabel(),fg){}.apply{contentDescription="日期 "+f.date}
        calendar.setOnClickListener{
            dialog.blur()
            DatePickerDialog(this,{_,y,m,day->
                f.date=LocalDate.of(y,m+1,day);calendar.text=dayLabel();calendar.contentDescription="日期 "+f.date
            },f.date.year,f.date.monthValue-1,f.date.dayOfMonth).show()
        }
        val syncButton=action("",fg){}
        val face=cardFace(c).apply{elevation=dp(3).toFloat()}
        val balance=text("",14,sub).apply{gravity=Gravity.CENTER}
        fun recalc(){
            val n=runCatching{cents(settled(f.amount))}.getOrDefault(0L)
            val adjusted=c.bal-(t?.delta?:0)+(if(!f.sync)0L else if(f.plus)n else -n)
            syncButton.text=if(f.sync)"同步余额" else "仅记录"
            syncButton.setTextColor(if(f.sync)blue else sub)
            syncButton.contentDescription=if(f.sync)"同步余额，点按改为仅记录" else "仅记录，点按改为同步余额"
            note.hint=if(f.plus)"余额增加" else "余额减少"
            balance.text=if(!f.sync&&j<0)"仅记录，不改变余额" else if(n>0)"记账后余额  "+money(adjusted) else "当前余额  "+money(c.bal)
            dialog.ready(n>0)
        }
        amount.onText{f.amount=it;recalc()}
        note.onText{f.note=it}
        syncButton.setOnClickListener{f.sync=!f.sync;recalc()}
        val direction=Segments(this,listOf("− 支出","+ 收入"),if(f.plus)1 else 0,Color.TRANSPARENT,
            if(dark)0xff505055.toInt() else 0xffe9e9ee.toInt()){f.plus=it==1;recalc()}
        with(dialog.dock){
            put(direction,dp(40),0,2f)
            for(v in listOf(calendar,syncButton)){
                v.setPadding(dp(2),0,dp(2),0);v.maxLines=1
                v.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,2)
                put(v,dp(40),0,if(v===syncButton)1.32f else 1f)
            }
        }
        recalc()
        dialog.reopen={transaction(i,j,f)}
        dialog.present(if(j<0)"记一笔" else "编辑交易",{f!=first},{
            val n=cents(settled(f.amount));require(n>0){"请填写正数金额"}
            replace(i,c.change(j,Tx(f.date.toString(),f.note.ifBlank{if(f.plus)"收入" else "支出"},if(f.plus)n else -n,f.sync)))
        },if(j<0)amount else null,face){
            amountHeader(this@MainActivity,face,amount,balance)
            put(row().apply{
                setPadding(dp(4),0,dp(4),0)
                put(text("备注"));put(note,dp(50),0,1f)
            },dp(50),22)
            if(j>=0)put(action("删除交易",red){confirm("删除这笔交易？","同步过的金额会从余额中撤销。"){replace(i,c.change(j,null))}})
        }
    }
}
