#############################################
#
# 对于一些基本指令的添加
#
#############################################
-optimizationpasses 5
# Plugin boundaries are applied after R8. Cross-boundary inlining and synthetic
# class merging can make even Application construction depend on absent plugins.
# Shared binary names must survive independent host/plugin updates.
# Optional payloads remain encrypted and signed by the release issuer.
-dontoptimize
-dontobfuscate
-dontusemixedcaseclassnames
-dontskipnonpubliclibraryclasses
-dontskipnonpubliclibraryclassmembers
-dontpreverify
-verbose
-printmapping proguardMapping.txt
-optimizations !code/simplification/cast,!field/*,!class/merging/*
-keepattributes *Annotation*,InnerClasses
-keepattributes EnclosingMethod, InnerClasses
-keepattributes *Annotation*
-keepattributes Signature
-keepattributes LineNumberTable
-renamesourcefileattribute SourceFile

# 重新包装所有重命名的包并放在给定的单一包中

# 将包里的类混淆成n个再重新打包到一个统一的package中  会覆盖flattenpackagehierarchy选项

# 把混淆类中的方法名也混淆了
#############################################
#
# Android开发中一些需要保留的公共部分
#
#############################################

# 保留我们使用的四大组件，自定义的Application等等这些类不被混淆
# 因为这些子类都有可能被外部调用
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Application.**
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider
-keep public class * extends android.app.backup.BackupAgentHelper
-keep public class * extends android.preference.Preference
-keep public class * extends android.view.View
-keep public class com.android.vending.licensing.ILicensingService.**

# 保留support下的所有类及其内部类
-keep class android.support.** {*;}
# 保留继承的

-dontwarn com.google.android.material.**
-dontnote com.google.android.material.**
-dontwarn androidx.**
#-keep public class * extends androidx.**

-keep class org.xmlpull.v1.** {*;}

-dontwarn org.fourthline.cling.**
-keep class org.fourthline.cling.** { *; }

# 保留R下面的资源
-keep class **.R$* {*;}

# 保留本地native方法不被混淆
-keepclasseswithmembernames class * {
    native <methods>;
}

# 保留在Activity中的方法参数是view的方法，
# 这样以来我们在layout中写的onClick就不会被影响
-keepclassmembers class * extends android.app.Activity{
    public void *(android.view.View);
}

# 保留枚举类不被混淆
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# 保留我们自定义控件（继承自View）不被混淆
-keep public class * extends android.view.View{
    *** get*();
    void set*(***);
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

-keep public class * extends androidx.recyclerview.widget.RecyclerView$LayoutManager{
    *** get*();
    void set*(***);
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

-keep class com.orhanobut.hawk.** { *; }

# 保留Parcelable序列化类不被混淆
-keep class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}

# 保留Serializable序列化的类不被混淆
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    !static !transient <fields>;
    !private <fields>;
    !private <methods>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# 对于带有回调函数的onXXEvent、**On*Listener的，不能被混淆
-keepclassmembers class * {
    void *(**On*Event);
    void *(**On*Listener);
}
#xwalk
-keep class org.xwalk.core.** { *; }
-keep class org.crosswalk.engine.** { *; }
-keep class org.chromium.** { *; }
-dontwarn android.view.**
-dontwarn android.media.**
-dontwarn org.chromium.**
#okhttp
-dontwarn okhttp3.**
#okio
-dontwarn okio.**
#loadsir
-dontwarn com.kingja.loadsir.**
-keep class com.kingja.loadsir.** {*;}
#gson
# Gson specific classes
-dontwarn sun.misc.**
#-keep class com.google.gson.stream.** { *; }
# Application classes that will be serialized/deserialized over Gson
-keep class com.google.gson.examples.android.model.** { <fields>; }
# Prevent proguard from stripping interface information from TypeAdapter, TypeAdapterFactory,
# JsonSerializer, JsonDeserializer instances (so they can be used in @JsonAdapter)
-keep class * extends com.google.gson.TypeAdapter
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer
# Prevent R8 from leaving Data object members always null
-keepclassmembers,allowobfuscation class * {
  @com.google.gson.annotations.SerializedName <fields>;
}
# Gson 通过字段名反序列化源站首页分类和影片列表。
-keepclassmembers class com.github.tvbox.osc.bean.AbsJson {
  <fields>;
}
-keepclassmembers class com.github.tvbox.osc.bean.AbsJson$* {
  <fields>;
}
-keepclassmembers class com.github.tvbox.osc.bean.AbsSortJson {
  <fields>;
}
-keepclassmembers class com.github.tvbox.osc.bean.AbsSortJson$* {
  <fields>;
}
-keep,allowobfuscation,allowoptimization class * extends com.google.gson.reflect.TypeToken
#xstream
-keep class com.thoughtworks.xstream.converters.extended.SubjectConverter { *; }
-keep class com.thoughtworks.xstream.converters.extended.ThrowableConverter { *; }
-keep class com.thoughtworks.xstream.converters.extended.StackTraceElementConverter { *; }
-keep class com.thoughtworks.xstream.converters.extended.CurrencyConverter { *; }
-keep class com.thoughtworks.xstream.converters.extended.RegexPatternConverter { *; }
-keep class com.thoughtworks.xstream.converters.extended.CharsetConverter { *; }
-keep class com.thoughtworks.xstream.** { *; }
#eventbus
-keepclassmembers class * {
    @org.greenrobot.eventbus.Subscribe <methods>;
}
-keep enum org.greenrobot.eventbus.ThreadMode { *; }
# And if you use AsyncExecutor:
-keepclassmembers class * extends org.greenrobot.eventbus.util.ThrowableFailureEvent {
    <init>(java.lang.Throwable);
}
#bugly
-dontwarn com.tencent.bugly.**
-keep public class com.tencent.bugly.**{*;}
-keep class android.support.**{*;}

#dkplayer
-keep class com.dueeeke.videoplayer.** { *; }
-dontwarn com.dueeeke.videoplayer.**

# IjkPlayer
-keep class tv.danmaku.ijk.** { *; }
-dontwarn tv.danmaku.ijk.**

# ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# 实体类
#-keep class com.github.tvbox.osc.bean.** { *; }
#CardView
-keep class com.github.tvbox.osc.ui.tv.widget.card.**{*;}
#ViewObj
-keep class com.github.tvbox.osc.ui.tv.widget.ViewObj{
    <methods>;
}

-keep class com.github.catvod.Proxy { *; }
-keep class com.github.catvod.crawler.*{*;}
-keep class com.github.catvod.net.** { *; }
-keepclassmembers class com.github.tvbox.osc.base.App {
    public android.app.Activity getCurrentActivity();
}
-keep class com.github.tvbox.osc.bean.ProxyRule { *; }
-keep class com.github.tvbox.osc.util.net.** { *; }
# 迅雷下载模块
-keep class com.xunlei.downloadlib.** {*;}
# quickjs引擎
#-keep class com.github.tvbox.quickjs.** {*;}
-keep class com.whl.quickjs.** {*;}
# 支持影视的ali相关的jar
-keep class com.google.gson.**{*;}
# Zxing
-keep class com.google.zxing.**{*;}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
# Cronet支持http3
-keep class com.google.net.cronet.**{*;}
-keep class org.chromium.net.**{*;}

# Nano
-keep class fi.iki.elonen.** { *; }

# Python支持
#-keep public class com.undcover.freedom.pyramid.** { *; }
#-dontwarn com.undcover.freedom.pyramid.**
#-keep public class com.chaquo.python.** { *; }
#-dontwarn com.chaquo.python.**

# xstream 可选驱动的引用，Android 上不加载
-dontwarn com.bea.xml.stream.MXParserFactory -dontwarn com.bea.xml.stream.XMLOutputFactoryBase -dontwarn com.ctc.wstx.stax.WstxInputFactory -dontwarn com.ctc.wstx.stax.WstxOutputFactory -dontwarn java.awt.BorderLayout -dontwarn java.awt.Color -dontwarn java.awt.Component -dontwarn java.awt.Container -dontwarn java.awt.Dimension -dontwarn java.awt.Font -dontwarn java.awt.LayoutManager -dontwarn java.awt.Rectangle -dontwarn java.awt.Toolkit -dontwarn java.awt.Window -dontwarn java.awt.datatransfer.Clipboard -dontwarn java.awt.datatransfer.ClipboardOwner -dontwarn java.awt.datatransfer.StringSelection -dontwarn java.awt.datatransfer.Transferable -dontwarn java.awt.event.ActionEvent -dontwarn java.awt.event.ActionListener -dontwarn java.awt.event.ItemListener -dontwarn java.awt.event.WindowEvent -dontwarn java.awt.event.WindowListener -dontwarn java.beans.BeanInfo -dontwarn java.beans.IntrospectionException -dontwarn java.beans.Introspector -dontwarn java.beans.PropertyDescriptor -dontwarn java.beans.PropertyEditor -dontwarn javax.activation.ActivationDataFlavor -dontwarn javax.swing.AbstractAction -dontwarn javax.swing.AbstractButton -dontwarn javax.swing.BorderFactory -dontwarn javax.swing.Box -dontwarn javax.swing.BoxLayout -dontwarn javax.swing.Icon -dontwarn javax.swing.ImageIcon -dontwarn javax.swing.JButton -dontwarn javax.swing.JCheckBox -dontwarn javax.swing.JComboBox -dontwarn javax.swing.JDialog -dontwarn javax.swing.JFrame -dontwarn javax.swing.JLabel -dontwarn javax.swing.JPanel -dontwarn javax.swing.JScrollPane -dontwarn javax.swing.JTable -dontwarn javax.swing.JToolBar -dontwarn javax.swing.ListSelectionModel -dontwarn javax.swing.SwingUtilities -dontwarn javax.swing.border.Border -dontwarn javax.swing.border.TitledBorder -dontwarn javax.swing.event.ListSelectionListener -dontwarn javax.swing.plaf.FontUIResource -dontwarn javax.swing.table.AbstractTableModel -dontwarn javax.swing.table.DefaultTableCellRenderer -dontwarn javax.swing.table.JTableHeader -dontwarn javax.swing.table.TableCellRenderer -dontwarn javax.swing.table.TableColumn -dontwarn javax.swing.table.TableColumnModel -dontwarn javax.swing.table.TableModel -dontwarn javax.xml.bind.DatatypeConverter -dontwarn javax.xml.stream.Location -dontwarn javax.xml.stream.XMLInputFactory -dontwarn javax.xml.stream.XMLOutputFactory -dontwarn javax.xml.stream.XMLStreamException -dontwarn javax.xml.stream.XMLStreamReader -dontwarn javax.xml.stream.XMLStreamWriter -dontwarn net.sf.cglib.proxy.Callback -dontwarn net.sf.cglib.proxy.CallbackFilter -dontwarn net.sf.cglib.proxy.Enhancer -dontwarn net.sf.cglib.proxy.Factory -dontwarn net.sf.cglib.proxy.NoOp -dontwarn net.sf.cglib.proxy.Proxy -dontwarn nu.xom.Attribute -dontwarn nu.xom.Builder -dontwarn nu.xom.Document -dontwarn nu.xom.Element -dontwarn nu.xom.Elements -dontwarn nu.xom.Node -dontwarn nu.xom.ParentNode -dontwarn nu.xom.ParsingException -dontwarn nu.xom.Text -dontwarn nu.xom.ValidityException -dontwarn org.codehaus.jettison.AbstractXMLStreamWriter -dontwarn org.codehaus.jettison.mapped.Configuration -dontwarn org.codehaus.jettison.mapped.MappedNamespaceConvention -dontwarn org.codehaus.jettison.mapped.MappedXMLInputFactory -dontwarn org.codehaus.jettison.mapped.MappedXMLOutputFactory -dontwarn org.dom4j.Attribute -dontwarn org.dom4j.Branch -dontwarn org.dom4j.Document -dontwarn org.dom4j.DocumentException -dontwarn org.dom4j.DocumentFactory -dontwarn org.dom4j.Element -dontwarn org.dom4j.io.OutputFormat -dontwarn org.dom4j.io.SAXReader -dontwarn org.dom4j.io.XMLWriter -dontwarn org.dom4j.tree.DefaultElement -dontwarn org.jdom.Attribute -dontwarn org.jdom.Content -dontwarn org.jdom.DefaultJDOMFactory -dontwarn org.jdom.Document -dontwarn org.jdom.Element -dontwarn org.jdom.JDOMException -dontwarn org.jdom.JDOMFactory -dontwarn org.jdom.Text -dontwarn org.jdom.input.SAXBuilder -dontwarn org.jdom2.Attribute -dontwarn org.jdom2.Content -dontwarn org.jdom2.DefaultJDOMFactory -dontwarn org.jdom2.Document -dontwarn org.jdom2.Element -dontwarn org.jdom2.JDOMException -dontwarn org.jdom2.JDOMFactory -dontwarn org.jdom2.Text -dontwarn org.jdom2.input.SAXBuilder -dontwarn org.joda.time.DateTime -dontwarn org.joda.time.DateTimeZone -dontwarn org.joda.time.format.DateTimeFormatter -dontwarn org.joda.time.format.ISODateTimeFormat -dontwarn org.kxml2.io.KXmlParser -dontwarn org.xmlpull.mxp1.MXParser

#############################################
# Room：生成的 AppDataBase_Impl 靠类名反射加载，
# 被 -repackageclasses 改名后会抛 Failed to create an instance
#############################################
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class com.github.tvbox.osc.data.** { *; }
# ===== app-mobile 专属补充（Compose/R8 时代规则，TV 共用文件未动） =====
# Go 多线程代理（GoProxyManager）反射调用 okhttp 构造请求，必须整包保留
-keep class okhttp3.** {*;}
-keep class okio.** {*;}
-dontwarn okhttp3.**
-dontwarn okio.**
# Gson 反射：保留被序列化模型字段名（Hawk/TmdbStore 存对象走 Gson）
-keep class com.google.gson.reflect.TypeToken { *; }
-keep,allowobfuscation,allowshrinking class * extends com.google.gson.reflect.TypeToken
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keepclassmembers class com.github.tvbox.osc.mobile.** { <fields>; }
# Kotlin 元数据（R8 默认处理，双保险）
-dontwarn kotlin.**
# 移动端不用的模块告警静音
-dontwarn com.xunlei.downloadlib.**
-dontwarn com.p2p.**

# Node 运行时 JNI 符号带包名（Java_com_github_tvbox_osc_mobile_node_NodeRuntime_*），整包保留
-keep class com.github.tvbox.osc.mobile.node.** { *; }

# Signed capability descriptors and JNI refer to these names across the host boundary.
-keep class com.github.tvbox.osc.mobile.plugins.BuiltinMobileUiPlugin { public <init>(); public *; }
-keep class com.github.tvbox.osc.mobile.security.NativeIdentity { *; }
-keep class com.github.tvbox.osc.mobile.bootstrap.** { *; }
-keep class com.github.tvbox.osc.mobile.security.** { *; }
-keep class com.github.tvbox.osc.mobile.MobileApp { *; }
-keep class com.github.tvbox.osc.mobile.MainActivity { *; }
-keep class com.github.tvbox.osc.mobile.plugins.MobileUiPlugin { *; }
-keep class com.github.tvbox.osc.mobile.plugins.MobileUiPlugins { *; }
# 扩展插件：入口按名字反射加载，接入接口是本体与已发布扩展之间的稳定接口
-keep class com.github.tvbox.osc.mobile.ext.*.PluginEntry { public <init>(); public *; }
-keep class com.github.tvbox.osc.mobile.extension.** { *; }

# Released UI 1.0.12 calls these host methods even when the current UI no longer does.
-keep class kotlin.ranges.IntRange {
    public boolean contains(int);
}

# Keep only the member so R8 preserves the released facade's class shape.
-keepclassmembers class kotlinx.coroutines.flow.FlowKt {
    public static java.lang.Object emitAll(kotlinx.coroutines.flow.FlowCollector, kotlinx.coroutines.flow.Flow, kotlin.coroutines.Continuation);
}

# JS 源的请求/响应参数靠 Gson 反射填字段，混淆后类被合并会解析失败
-keep class com.github.catvod.crawler.js.Req { *; }
-keep class com.github.catvod.crawler.js.Res { *; }

# media3 组件（androidx.media3 除 common/ui、doikki exo、ExoMediaPlayerFactory）整包 keep：
# 否则整包裁剪一有变动，它就被判成有变化重发一次，实际内容没改
-keep class androidx.media3.container.** { *; }
-keep class androidx.media3.database.** { *; }
-keep class androidx.media3.datasource.** { *; }
-keep class androidx.media3.decoder.** { *; }
-keep class androidx.media3.extractor.** { *; }
-keep class androidx.media3.exoplayer.** { *; }
-keep class xyz.doikki.videoplayer.exo.** { *; }
-keep class com.github.tvbox.osc.player.Exo** { *; }

# ===== personal.16 全内置 release 补充 keep =====
# MPV jdtech 适配层 JNI 按类名回调
-keep class dev.jdtech.mpv.** { *; }
-dontwarn dev.jdtech.mpv.**
# Python Chaquopy 反射入口
-keep class com.chaquo.python.** { *; }
-keep class com.undcover.freedom.pyramid.** { *; }
-dontwarn com.chaquo.python.**
# jar 爬虫宿主 API：外部 jar dex 按类名引用
-keep class com.github.catvod.** { *; }
# QuickJS 桥
-keep class com.whl.quickjs.** { *; }
-keep class com.github.tvbox.quickjs.** { *; }
# 扩展直注册入口与接口
-keep class com.github.tvbox.osc.mobile.ext.** { *; }
-keep class com.github.tvbox.osc.mobile.extension.** { *; }

# personal.22: jar/PY/JS 爬虫运行时按类名引用宿主 API，R8 裁剪会让模拟器首页 homeContent 失败
-keep class com.github.tvbox.osc.** { *; }
-keep class org.jsoup.** { *; }
-keep class com.google.gson.** { *; }
