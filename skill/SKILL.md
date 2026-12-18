---
name: xhzb-java-dev
description: >
  xhzb养老护理平台Java后端开发规范。当用户要求开发新功能、新增接口、修改业务逻辑、
  新增数据表、或任何涉及Controller/Service/Mapper/Entity的Java代码编写时，必须使用此技能。
  涵盖三层架构规范、实体类规则、注解规范、返回规范、SQL规范及代码风格等完整开发约定。
  触发场景包括但不限于：Java开发、Spring Boot、MyBatis-Plus、若依框架、CRUD功能、
  接口开发、数据库表设计、护理平台功能开发。
---

# xhzb 养老护理平台 Java 后端开发规范

## 开发流程总览

收到开发需求后，按以下流程推进：

1. 明确需求：有 API 接口文档则按文档开发；**无接口文档必须先向用户确认接口设计后再编码**。
2. 确认数据表：优先从 `sql/xhzb.sql` 查找表结构；找不到时询问用户是否需要新建表。
3. 编写代码：按本规范的三层架构、实体类、注解、返回格式、SQL 规范逐层实现。
4. 自查：确保表名/字段名与 xhzb.sql 严格一致，返回格式使用项目统一响应类。

## 项目结构

```
xhzb-bj02/
├── sql/xhzb.sql                  # 数据库建表+初始化脚本（表结构权威来源）
├── xhzb-common/                  # 公共模块（BaseController, AjaxResult, ServiceException 等）
├── xhzb-framework/               # 框架模块
├── xhzb-system/                  # 系统模块
├── xhzb-admin/                   # 若依后台管理（Vue3 + Element Plus）
├── xhzb-nursing-platform/        # 护理业务模块（本技能主要作用域）
│   └── src/main/java/com/xhzb/nursing/
│       ├── controller/           # 控制器层
│       ├── service/              # 服务接口（前缀 I，如 INursingProjectService）
│       ├── service/impl/         # 服务实现（后缀 Impl，如 NursingProjectServiceImpl）
│       ├── mapper/               # MyBatis Mapper 接口
│       ├── domain/               # 数据库实体类（继承 BaseEntity）
│       │   ├── dto/              # 请求入参 DTO
│       │   └── vo/               # 响应出参 VO
│       └── util/                 # 工具类
└── xhzb-generator/               # 代码生成器模块
```

## 一、三层架构规范

统一使用 **Controller → Service → Mapper** 三层架构，严格区分职责：

### Controller 层
- 类上使用 `@RestController` + `@RequestMapping("/模块/实体")`
- 类上使用 `@Tag(name = "xxx相关接口")` 添加 Swagger 分组
- **仅负责接收参数和调用 Service**，不编写任何业务逻辑
- 必须继承 `com.xhzb.common.core.controller.BaseController`
- 使用 `@Autowired` 注入 Service
- 方法上使用 `@Operation(summary = "xxx")` 添加 Swagger 描述

参考示例 (`xhzb-nursing-platform/.../controller/NursingProjectController.java:34-122`)：
```java
@RestController
@RequestMapping("/nursing/project")
@Tag(name = "护理项目相关接口")
public class NursingProjectController extends BaseController {
    @Autowired
    private INursingProjectService nursingProjectService;

    @GetMapping("/all")
    @Operation(summary = "查询所有护理项目")
    public AjaxResult listAll() {
        return success(nursingProjectService.listAll());
    }

    @GetMapping("/list")
    @PreAuthorize("@ss.hasPermi('nursing:project:list')")
    @Operation(summary = "查询护理项目列表")
    public TableDataInfo list(NursingProject nursingProject) {
        startPage();
        List<NursingProject> list = nursingProjectService.selectNursingProjectList(nursingProject);
        return getDataTable(list);
    }
}
```

### Service 层
- 接口名以 `I` 开头，放在 `service/` 包下
- 接口必须继承 `com.baomidou.mybatisplus.extension.service.IService<Entity>`
- 实现类名以 `Impl` 结尾，放在 `service/impl/` 包下
- 实现类必须继承 `com.baomidou.mybatisplus.extension.service.impl.ServiceImpl<Mapper, Entity>`
- 实现类使用 `@Service` 注解
- **核心业务逻辑写在 Service 层**，优先调用 MyBatis-Plus 提供的内置方法（`getById`、`save`、`updateById`、`removeById`、`list` 等）
- 复杂查询通过注入 Mapper 调用自定义 SQL

参考示例 (`xhzb-nursing-platform/.../service/impl/NursingProjectServiceImpl.java:25-131`)：
```java
@Service
public class NursingProjectServiceImpl
        extends ServiceImpl<NursingProjectMapper, NursingProject>
        implements INursingProjectService {

    @Autowired
    private NursingProjectMapper nursingProjectMapper;

    @Override
    public NursingProject selectNursingProjectById(Long id) {
        return getById(id);  // 优先使用 MyBatis-Plus 内置方法
    }

    @Override
    public int insertNursingProject(NursingProject nursingProject) {
        return save(nursingProject) ? 1 : 0;
    }
}
```

### Mapper 层
- 接口使用 `@Mapper` 注解
- 必须继承 `com.baomidou.mybatisplus.core.mapper.BaseMapper<Entity>`
- **只负责数据库操作**，编写自定义 SQL 或使用 MyBatis-Plus Wrapper
- 简单查询可直接用 `@Select` / `@Insert` / `@Update` / `@Delete` 注解
- 复杂 SQL 在 `resources/mybatis/` 下编写 XML 映射文件

参考示例 (`xhzb-nursing-platform/.../mapper/NursingProjectMapper.java:17-69`)：
```java
@Mapper
public interface NursingProjectMapper extends BaseMapper<NursingProject> {
    // 自定义 SQL 方法声明
    public List<NursingProject> selectNursingProjectList(NursingProject nursingProject);

    @Select("select id value, name label from nursing_project where status = 1")
    List<NursingProjectVo> listAll();
}
```

## 二、实体类规则

### Domain 实体（数据库映射）
- 放在 `domain/` 包下，类名与数据表名对应（驼峰命名）
- 必须继承 `com.xhzb.common.core.domain.BaseEntity`
- 使用 Lombok `@Data` 注解自动生成 getter/setter
- 使用 `@Schema(description = "xxx")` 为 Swagger 提供字段描述
- 每个字段添加单行 `/** 注释 */`
- 使用 `@Excel(name = "xxx")` 标注需要导出的字段

参考示例 (`xhzb-nursing-platform/.../domain/NursingProject.java:1-62`)：
```java
@Data
@Schema(description = "护理项目实体")
public class NursingProject extends BaseEntity {
    private static final long serialVersionUID = 1L;

    /** 编号 */
    @Schema(title = "编号")
    private Long id;

    /** 名称 */
    @Excel(name = "名称")
    @Schema(title = "名称")
    private String name;
}
```

### DTO 实体（请求入参）
- 放在 `domain/dto/` 包下
- 当现有 Domain 实体无法匹配入参结构时创建
- 使用 `@Data` + `@Schema` 注解
- 按需添加参数校验注解（如 `@NotNull`、`@NotBlank` 等）

参考示例 (`xhzb-nursing-platform/.../domain/dto/NursingPlanDto.java:1-39`)：
```java
@Data
@Schema(description = "护理计划DTO")
public class NursingPlanDto {
    @Schema(title = "编号")
    private Long id;

    /** 计划名称 */
    @Schema(title = "计划名称")
    private String planName;
}
```

### VO 实体（接口响应）
- 放在 `domain/vo/` 包下
- 当现有实体不满足返回结构时创建（如下拉选项、列表视图、统计结果等）
- 使用 `@Data` 注解，每个字段添加注释

参考示例 (`xhzb-nursing-platform/.../domain/vo/NursingProjectVo.java:1-17`)：
```java
@Data
public class NursingProjectVo {
    /** 名称 */
    private String label;

    /** 值（ID） */
    private String value;
}
```

## 三、框架注解规范

- **Service 层优先调用 MyBatis-Plus 内置方法**：`getById()`、`save()`、`updateById()`、`removeById()`、`list()` 等，避免写简单的单表 CRUD SQL
- **权限控制**：需要权限校验的接口方法添加若依权限注解 `@PreAuthorize("@ss.hasPermi('module:entity:action')")`
- **事务管理**：涉及多表写入的复杂业务方法，在 Service 实现类方法上添加 `@Transactional(rollbackFor = Exception.class)`
- **操作日志**：增删改操作添加 `@Log(title = "模块名", businessType = BusinessType.INSERT/UPDATE/DELETE)`
- 使用 MyBatis-Plus 的 `Wrappers.lambdaQuery()` 构建类型安全的查询条件，避免字符串拼接

## 四、返回规范

- **普通响应**：所有接口统一使用 `com.xhzb.common.core.domain.AjaxResult` 封装，通过继承的 `BaseController.success()` / `BaseController.error()` 快捷方法返回
- **分页响应**：使用 `com.xhzb.common.core.page.TableDataInfo`，调用流程：
  1. Controller 方法内先调用 `startPage()` 开启分页
  2. 调用 Service 获取数据列表
  3. 调用 `getDataTable(list)` 返回分页结果
- **操作结果**：增删改操作使用 `toAjax(int rows)` 或 `toAjax(boolean result)` 返回

## 五、SQL 与表规范

### 查询现有表
- 优先从 `sql/xhzb.sql` 中查找表结构（使用 Read 工具读取该文件）
- 该文件包含完整的 DDL（CREATE TABLE）和初始化数据（INSERT）
- 可通过搜索 `CREATE TABLE \`表名\`` 快速定位

### 表名与字段命名
- **表名、字段名、字段类型必须严格与 xhzb.sql 保持一致**
- 数据表使用小写+下划线命名（如 `nursing_project`、`nursing_plan`）
- Java 实体类使用驼峰命名，MyBatis-Plus 自动做下划线映射

### 新建表规范
- 遵循 xhzb.sql 的语法规范：
  - 使用 `bigint` 作为主键（`NOT NULL AUTO_INCREMENT`）
  - 统一包含 `create_time`、`update_time`、`create_by`、`update_by`、`remark` 等标准字段
  - 引擎使用 `InnoDB`，字符集 `utf8mb4 COLLATE utf8mb4_0900_ai_ci`
  - 表和字段均添加 `COMMENT` 注释
  - 索引使用 `USING BTREE`
- 新表 DDL 追加到 `sql/xhzb.sql` 文件末尾

### Mapper SQL 编写
- 简单 SQL 使用注解直接在 Mapper 接口方法上编写
- 复杂、动态 SQL 在 `resources/mybatis/` 下放置同名 XML 文件
- 涉及多表关联、动态条件的查询推荐使用 XML 方式

## 六、代码风格

- **命名**：Java 统一驼峰命名（类名大驼峰，方法/变量小驼峰）
- **注释**：类和方法添加标准 JavaDoc 注释，字段添加单行注释
- **异常处理**：优先使用项目自定义异常 `com.xhzb.common.exception.ServiceException`（通过 `throw new ServiceException("错误信息")` 抛出），不随意抛出原生异常
- **代码格式**：缩进统一，导入整洁，无多余空行
- 遵循现有代码的风格和模式，保持项目一致性

## 七、快速开发检查清单

开发新功能时按以下清单逐项确认：

- [ ] 无接口文档时已向用户确认接口设计
- [ ] 数据表已从 xhzb.sql 确认（或已新建并追加 DDL）
- [ ] Controller 继承 BaseController，仅做参数接收和方法调用
- [ ] Service 接口继承 IService，实现类继承 ServiceImpl
- [ ] Mapper 接口继承 BaseMapper，标注 @Mapper
- [ ] 入参使用 DTO（如有必要），响应使用 VO（如有必要）
- [ ] Domain 实体继承 BaseEntity，使用 @Data 和 @Schema
- [ ] 优先使用 MyBatis-Plus 内置 CRUD 方法
- [ ] 需要权限的方法添加 @PreAuthorize
- [ ] 多表写操作添加 @Transactional
- [ ] 返回格式使用 AjaxResult / TableDataInfo
- [ ] 表名和字段名与 xhzb.sql 一致
- [ ] 使用 ServiceException 处理业务异常
