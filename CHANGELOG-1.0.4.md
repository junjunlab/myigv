# myigv 1.0.4 使用说明

本版基于 IGV 2.19.8。源码目录沿用 `myigv_v1.4`。本机可双击 `启动myigv.bat`，修改源码后用 `重新编译并启动myigv.bat`。通用 ZIP 需要 Java 21，解压到可写目录后运行 `myigv.bat` 或 `myigv.sh`。Windows 应用镜像自带运行时，解压后运行 `myigv.exe`。

## 1.0.4 轨道、图例与绘图更新

- 在搜索框输入单个基因或坐标后，环形图定位到解析出的区间，包含搜索设置的侧翼。单染色体与 **All** 的缩放分别保存。切回 **All** 时不会把单基因区间放大到整个染色体扇区。若之前在 **All** 中单独缩放过扇区，可用 **View options → Reset zoom** 恢复全貌。
- 环形视图的 BigWig 和 bedGraph 柱形轨道按连续的弧形阶梯轮廓填充，消除相邻扇形的放射状条纹。零值和缺失区域保持空白，正负信号在零线处分开。预览与 PNG、PDF、SVG 导出共用同一绘制方式。
- Figure Designer 和命令行绘图默认使用 **BARS**。相邻柱体按阶梯轮廓连续填充，避免缩放预览和导出时产生竖条纹。保留原始分箱、零值和缺失区域。配置文件指定了 Style 时沿用指定样式。
- 在 **View → Track properties…** 多选轨道。勾选 **Rename** 后可用 `{n}` 和 `{name}` 批量命名，例如 `Sample {n} • {name}`。**Color sequence** 按选中轨道在列表中的顺序循环使用 OKABE_ITO、PAIRED 或 GRAYS。SINGLE 使用指定单色。**Undo** 和 **Redo** 在当前窗口中生效。
- 环形图的 **Project → Layers and legends…** 可批量显示、隐藏选中行，或锁定、重命名导入图层。Hi-C 和热图可以分别指定图例位置，选 None 隐藏，选 Inherit 继承。热图总开关仍然有效。环形图例覆盖设置只影响环形视图，保存在项目中。
- **Figure Designer → Layout** 提供 85 mm 单栏和 180 mm 双栏预设，均以 300 DPI 为起点。**Panel letters** 自动编号，**Genomic axis** 在反向分面中倒序标注。纸张宽度按 DPI 换算，字体、行高和间距仍按像素设置。预览为缩略图，请在导出文件中核对小字。
- **Signals → Signal colors** 可按顺序配色，SINGLE 沿用轨道已有颜色。**Signal bins** 为每个区域的采样格数上限，范围 1 到 20000，默认 800。增加格数无法恢复源数据缺失的细节。
- **Genes & loops** 可限制环两端中点间的最小和最大距离，最大值 0 表示不限。**Weight loop lines** 按区域内正分数的平方根调整弧线宽度。基因标签优先占用空闲行，空间不足时减少标签并提示重叠，建议增加行高或缩小区域。未知链方向不绘箭头。
- Sashimi 的 **Junction width and count labels… → Label counts at or above** 只控制计数文字的显示，不过滤弧线。设置对当前进程的 Sashimi 图生效。
- **Hi-C → MEAN** 对两份及以上已确认可比的矩阵逐格求算术均值，每份矩阵先按选择的方法处理。任一样本缺失的格子保持缺失，图中为灰色。自动比较模式选择共同分辨率，目标约 600 格以内。共享范围的整张网格以最大跨度确定共同分辨率。无共同分辨率、权重不可用或分箱边界不一致时停止并提示。请自行确认组装版本、实验条件和测序深度适合比较。

## 多区域排图

1. 先选择基因组，加载 BigWig、基因注释、BEDPE 或 Hi-C 轨道。打开 **View → Figure Designer…**，选择轨道并用上下箭头调整顺序。涉及两份样本时，列表中靠上的为 A。
2. 每行输入一个基因或区间，如 `chr1:10000001-20000000`。也可导入制表符分隔的 BED 文件。区间文本使用从 1 开始的闭区间，BED 使用从 0 开始的左闭右开区间。BED 第 4 列可作标题，第 6 列表示链方向。
3. 选择 REGION、TSS 或 TES。TSS 和 TES 需要正数侧翼长度，按链方向展示需要带链信息的输入。可设置列数、间距、标题、字体、行高和共享范围。
4. **Preview** 用于检查排版。**Export grid…** 导出整张网格图。**Batch…** 在所选目录中新建子目录，按区域输出，附带设置和结果清单。整图最多 60 个区域。支持 PNG、透明 PNG、TIFF、SVG 和 PDF。像素尺寸决定栅格细节，毫米、厘米和英寸按 DPI 换算。
5. **Save settings…** 和 **Load settings…** 用于复用配置。分享前检查配置中包含的本地路径、区域及轨道名称。

### 信号与 Hi-C

- 信号支持折线、面积、柱形、阶梯、热图、叠加和镜像，可选平滑、对数、Z 分数或最小最大值缩放。求和、差值、比值、对数比值、中位数、平均值及 SD / SEM 运算要求 RAW、平滑半径 0、倍率 1。共享范围以当前输出图内的轨道为单位，批量导出的各页分别计算。
- Hi-C 的 SPLIT 模式上三角为 A，下三角为 B。也可选差值、比值或对数比值。请先确认两份数据的组装版本、分辨率和处理方法可比，再勾选 **Matched inputs**。这个选项记录使用者的确认，无法验证数据来源。
- AS_STORED 读取文件原值。KR、VC、VC_SQRT、SCALE 需要对应分辨率的 Juicer 权重。COOLER_BALANCED 需要 Cooler 的 `bins/weight`。WINDOW_OE 的期望值由当前窗口内相同距离的像素计算，切换窗口会改变结果。单个矩阵最多 1000 个 bin，超过时请缩小区域或增大 bin。
- **Clip percentile** 调整颜色显示上限。比较时同时核对图例的数值范围，缺失值与零分开处理。
- 基因轨道可按名称筛选、突出显示、保留最长条目，并设置外显子高度和箭头间距。环形链接层可按分数和距离筛选。

## 环形项目与轨道

- **保存完整项目**　使用环形视图的 **Project → Save complete session…**，或 **File → Save Session…**。同一份 XML 中保存 IGV 会话、环形图层与导入数据、图层顺序、样式、缩放、窗口及视图模式。用 **Open complete session…** 或 **File → Open Session…** 打开，IGV 会重新加载轨道。XML 记录数据路径，使用时仍需能访问原始数据和基因组。
- **找回移动的文件**　通过桌面界面打开含环形项目的本地 XML 时，如果本地轨道文件已移动，选中缺失路径，点 **Locate selected file…**，逐个指定替换文件，再点 **Use replacements**。请确认样本身份和索引相匹配。替换仅用于本次打开，另存 XML 可以保留新路径。跳过的资源可能缺失。
- **只保存环形设置和数据**　**Project → Save circular project…** 保存独立 JSON。恢复时先打开相同基因组和对应普通轨道，再选择 **Open project or template…**。旧版 JSON 仍可使用。XML 和 JSON 均可能包含注释内容和路径，分享前请检查。
- **Save style template…** 只保留样式设置和匹配普通轨道所需的标识。可调整中心文字、染色体顺序、扇区间距和 Hi-C 色阶。默认共享色阶，选择独立色阶后不能直接按不同扇区的颜色比较数值。
- **View → Track properties…** 支持多选、复制样式和按勾选字段修改。撤销与重做限于该窗口中的属性操作。Sashimi 增加线宽和字号调节。
- **View → Performance…** 可调整缓存、预读、读取线程和画质。保存后重启生效。SFTP 预读会丢弃过时请求，短读时在当前连接重试。目录收藏和最近访问记录在当前进程内保留。

## 定时备份与异常退出恢复

打开 **File → Autosaved Sessions → Autosave settings…** 或环形视图 **Project → Autosaved Sessions**。将定时备份保留数设为正整数并指定分钟间隔，确认后立即生效。保留数 0 表示关闭定时备份。默认设置为每 10 分钟检查、保留数 0、退出保存开启、启动恢复关闭，已有偏好优先。

如果希望崩溃后能恢复，建议设置每 5 分钟保留最近 5 份。非正常关闭时只能恢复到最近一次成功保存的状态。重启后从 **Autosaved Sessions** 选取备份，或预先勾选 **Open the most recent complete backup on startup** 自动打开。启动恢复会跳过截断或无法解析的 XML。启动参数指定了会话、数据、基因组、区域或批处理脚本时，优先执行指定操作。外部文件可用性仍需重新检查。备份保存在当前应用数据目录，切换免安装目录前建议另存完整会话。

## 搜索和本地文件

- 所选注释索引中的同名基因保留不同位点。交互搜索可选候选位置。混合输入支持基因、区间和分隔符，环形区间与线性搜索使用相同的起点规则。
- 自动解压、注释排序和 FASTA 行长规范化使用独立的 `derived` 缓存。缓存按规范路径、大小和修改时间区分，启动参数 `-Dmyigv.cache=目录` 可指定缓存位置。确保缓存盘有足够空间存放解压副本和索引。源文件旁仍可能新建缺失的索引。失效的 GTF/GFF 索引会保留，并在缓存中另建副本。
- 离线包有 123 条资源记录。参考序列和未打包的远程轨道仍需可用的数据源。

## Windows 批量导出

在已构建的源码根目录执行。示例使用上级目录的本地文件。输出目录必须尚未存在，且父目录已经存在。通用 ZIP 内的命令入口是 `.\figure-batch.bat`，染色体长度表位于 `lib\genomes`。

```powershell
.\scripts\figure-batch.bat genomes\sizes\hg38.chrom.sizes examples\figure-batch.properties signal-out ..\Scr_R1_IP.bw ..\Scr_R1_input.bw
.\scripts\figure-batch.bat genomes\sizes\hg38.chrom.sizes examples\figure-comparison.properties hic-out ..\GSE280419_HiC_AID_0h.hic ..\GSE280419_HiC_AID_48h.hic
```

参数依次为染色体长度表、UTF-8 配置文件、新输出目录、轨道路径。配置中的多个区域用字面量 `\n` 分隔。检查 `export_report.tsv` 和进程退出码，部分区域失败时保留已经导出的结果并返回非零。多页 PDF 合并为 `combined.pdf`。

### 命令行整图和复现

设置 `Grid=true` 可直接输出一张多分面图。默认按区域分别导出。支持 `--help` 和 `--version`。以下示例在源码根目录运行。

```powershell
.\scripts\figure-batch.bat genomes\sizes\hg38.chrom.sizes examples\figure-grid.properties grid-out ..\Scr_R1_IP.bw ..\Scr_R1_input.bw ..\hg38_genes.bed
.\scripts\figure-batch.bat genomes\sizes\hg38.chrom.sizes grid-out\figure.properties replay-out
```

在 Windows 免安装目录中使用 `.\figure-batch.bat`。双样本或多样本均值模板见 `examples/figure-mean.properties`。这些模板的参数仅供演示，请按真实数据调整。命令行输出目录内的 `figure.properties` 会记录输入文件路径，分享前请检查。重放时若显式提供新轨道，按新的输入顺序读取。通用 ZIP 和 Windows ZIP 的 SHA-256 校验文件位于同一目录。

## 缓存与导出可靠性

- 线性 Hi-C 图像与绘制时使用的色阶一起缓存。拖动某个分面时，该分面的旧请求会失效。图像缓存按像素占用和数量控制，单幅超大画面可能超过缓存预算。
- 环形图会跳过排队中已经移出视野的细分窗口。重新加载数据源会清空色阶采样缓存。当前可见窗口数量超过缓存设置时，优先保留可见窗口。
- 环形图导出前按当前窗口检查数据。若仍在加载，可以等待或取消。遇到缺失区域时，请检查提示中的轨道名和区域。选择继续导出可能产生缺失数据的图片。若绘制期间出现新的读取错误，原有目标文件会保留。
- 加载本地压缩注释时会检查 BGZF 和 Tabix 索引。过期、空白或无法解析的索引会触发独立解压和重建，原文件及索引保留。缓存依据文件路径、大小和修改时间识别版本，无法识别同时保留大小与修改时间的内容替换。

## 验证范围

本地验证覆盖有重复名称的基因、区间、索引、缓存、环形 JSON、信号和接触矩阵计算及图片导出。新增测试涵盖快速缩放、切换染色体和分辨率、延迟读取以及绘图中途报错时的文件保护。真实数据示例使用两份 BigWig、两份 Juicer v8 文件和一份多分辨率 Cooler。其他格式版本、远程断线恢复、长时间内存表现、完整桌面交互和跨平台安装仍需分别验证。
