# 1.8.0
1. 支持 MyBatisX 配置与按钮中英文多语言及语言切换
2. 支持 Kotlin Mapper 接口方法级 SmartJPA 增删改查代码补全
3. 支持 Kotlin Generate Mybatis Sql、Advance、@Param 与 new statement 四个 Intention 功能
4. SQL 格式化支持多 dialect 可配置，提供全局配置页与项目级 .sqlformat 合并覆盖
5. 以 Reformat Code 钩子替代独立 Format SQL 动作，默认开启 SQL 格式化
6. 保护 Mapper XML 语句标签区域使 Ctrl+Alt+L 严格遵循 MybatisX SQL 规则
7. 支持 INSERT 语句按编辑器自适应宽度或固定宽度折行
8. SmartJPA 支持 JDK 17+ text block 注解 SQL
9. 修复 Kotlin Mapper XML 类与变量属性解析及跳转图标识别
10. <bind> 标签支持上移到 GroupOne，可用于 <where>、<set>、<choose> 等所有动态 SQL 节点；为 <bind> 变量名添加代码补全
11. 修复删除时主键不加 <if> 包裹导致全表删除
12. mybatis3-kotlin-demo 示例补充启动入口支持直接运行

# 1.5.4
1. 生成代码时, 选择gradle子模块无效的BUG
2. 修复dtd的支持, 对于www.mybatis.org的DTD进行支持,小鸟可以跳转
3. 修复order by生成代码错误的BUG
4. 修复安全删除无效的BUG
5. 修复between代码生成错误的BUG

# 1.5.2
1. 支持 生成的Entity实体类名希望可设置或跟数据表名保持一致
2. tinyint,smallint 默认映射为Integer
3. resultMap->result->property 查找setter方法时,支持特殊的setter写法
4. 无法生成代码时，提示具体原因
5. 修复insert模板生成代码问题
6. typeHandler 支持嵌套类的写法和报错提示
****
# 1.5.1
1. 修复alt+delete删除mapper方法时,关联删除xml声明
2. 修复insertSelective模板生成的字段名错误 by: makejava
3. 完善模板注释, 支持author
4. 完善mybatisx安装描述, 修复mybatis-plus3部分类无法使用JPA生成代码
5. 完善没有XML使用JPA生成代码的提示

# 1.5.0
1. 绑定接口名称和xml的namespace, 支持接口重命名
2. 多数据环境时, 加入databaseId
3. 生成的模板强制绑定domain
4. 修复jpa提示的insert,insertSelective的keyColumn错误问题
5. idea最低版本升级为2020.2
6. 加入updateSelective

# 1.4.17
1. 生成代码支持模块选择
2. 增加额外的列信息, 允许为空, 是否自增
3. 矢量图标, PR: intent
4. 完善默认提示的jdbcType跟随 resultMap
5. 修复insertSelective模板

# 1.4.16
1. 支持自定义实体类模板
2. 提供更多详细的字段属性支持

# 1.4.15
1. mapper接口中方法写在父类时, 可以跳转到多个子类
2. 支持返回类型为map的验证
3. 修复idea社区版本的别名检查

# 1.4.14
1. 修复嵌套collection标签问题
2. 生成代码暴露表的注释,jpa生成代码报错提供更详细的错误内容
3. mapper接口兼容default关键字
4. 生成的实体类支持去除前缀,后缀
5. 修复默认全量模板不支持多主键的问题

# 1.4.13
1. 修复kotlin类加载报错问题

# 1.4.12
1. 加入Kotlin支持, PR: chaosmo
2. 代码生成适配mybatis-plus3, PR: 李茂盛
3. 修复生成实体类未过滤静态字段导致子类没有忽略字段的BUG, 修复insert的JPA生成代码时, 默认按照3个字段的长度换行

# 1.4.11
1. 修复社区版本加载插件报错
2. 生成代码支持继承父类,并忽略生成关联的属性

# 1.4.10
1. 取消模板的界面配置
2. 增加countByFields的jpa提示
3. 修复Jpa生成代码时生成了错误的include标签
4. 生成代码兼容老版本的方式, 兼容deleteByPrimaryKey，insert,insertSelective,selectByPrimaryKey,updateByPrimaryKeySelective,updateByPrimaryKey
5. 修复mapper类对应多个xml文件无法跳转的问题， 会弹出多选框自行选择xml文件

# 1.4.9
1. 修复生成的实体类编码格式为GBK的问题,按照界面选择的编码格式进行生成

# 1.4.8
1. 修复社区版本的错误提示,数组越界,持久化 等异常

# 1.4.7
1. 对生成代码的部分改版, 采用模板代码生成的方式

# 1.4.6
1. `#{}` 的提示与跳转
2. 修复 jpa 提示中 in,between 结尾生成的xml是字段的问题（实际上应该是列名）
3. 修复 jsr 日期生成
4. 修复 springboot 识别yml报错， yml后缀别名识别支持
5. 完善实体类的头部加入表名注释

# 1.4.3
1. 修复 association 标签关联问题
2. 修复 resultType 返回 Map 标记红色
3. 修复 无法通过接口生成xml
4. 修复 yml 关联别名的 --- 分割

# 1.3.9
1. jpa支持oracle的两种插入方式(insertWithUnion,insertWithAll)
2. 支持if-test方式,对于String类型的字段加入非空判断
3. 修复lombok的链式setter支持
4. 支持注解方式生成代码

# 1.1.2
1. 加入jpa生成代码
2. 给mapper类和xml加入小鸟图标
