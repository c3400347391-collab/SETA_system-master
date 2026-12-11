-- SETA 演示数据库初始化脚本（建表 + 演示数据）
-- 由本机 MySQL 快照导出，供 Docker 首次启动时导入。
CREATE DATABASE IF NOT EXISTS software_eng CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE software_eng;

-- MySQL dump 10.13  Distrib 8.0.46, for Win64 (x86_64)
--
-- Host: 127.0.0.1    Database: software_eng
-- ------------------------------------------------------
-- Server version	8.0.46

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `admin`
--

DROP TABLE IF EXISTS `admin`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `admin` (
  `aid` int NOT NULL AUTO_INCREMENT,
  `username` varchar(20) NOT NULL,
  `password` varchar(32) NOT NULL,
  `name` varchar(20) NOT NULL,
  `phone` varchar(20) NOT NULL,
  `email` varchar(50) NOT NULL,
  PRIMARY KEY (`aid`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `admin`
--

LOCK TABLES `admin` WRITE;
/*!40000 ALTER TABLE `admin` DISABLE KEYS */;
INSERT INTO `admin` VALUES (2,'admin','admin','管理员','13800000000','admin@example.com');
/*!40000 ALTER TABLE `admin` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `anouncement`
--

DROP TABLE IF EXISTS `anouncement`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `anouncement` (
  `anid` int NOT NULL AUTO_INCREMENT,
  `tid` int NOT NULL,
  `coid` int NOT NULL,
  `adate` datetime NOT NULL,
  `title` varchar(30) NOT NULL,
  `content` varchar(100) NOT NULL,
  `type` char(1) NOT NULL DEFAULT 'n',
  `read_count` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`anid`),
  KEY `anounce_refer_teacher` (`tid`),
  KEY `anounce_refer_course` (`coid`),
  CONSTRAINT `anounce_refer_course` FOREIGN KEY (`coid`) REFERENCES `course` (`coid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `anounce_refer_teacher` FOREIGN KEY (`tid`) REFERENCES `teacher` (`tid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=20 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `anouncement`
--

LOCK TABLES `anouncement` WRITE;
/*!40000 ALTER TABLE `anouncement` DISABLE KEYS */;
INSERT INTO `anouncement` VALUES (1,1,1,'2026-12-09 09:16:09','课程时间变了','注意注意','e',0),(2,1,1,'2026-12-09 09:22:56','课程资料已经上传','同学们快下载','n',0),(6,1,3,'2026-12-09 09:16:09','课程资料已经上传','同学们快下载','e',0);
/*!40000 ALTER TABLE `anouncement` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `attend`
--

DROP TABLE IF EXISTS `attend`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `attend` (
  `sid` int NOT NULL,
  `clid` int NOT NULL,
  `gid` int DEFAULT NULL,
  KEY `attent_refer_student` (`sid`),
  KEY `attend_refer_class` (`clid`),
  KEY `attend_refer_group` (`gid`),
  CONSTRAINT `attend_refer_class` FOREIGN KEY (`clid`) REFERENCES `class` (`clid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `attend_refer_group` FOREIGN KEY (`gid`) REFERENCES `study_group` (`gid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `attent_refer_student` FOREIGN KEY (`sid`) REFERENCES `student` (`sid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `attend`
--

LOCK TABLES `attend` WRITE;
/*!40000 ALTER TABLE `attend` DISABLE KEYS */;
INSERT INTO `attend` VALUES (10001,1,NULL),(10002,1,NULL);
/*!40000 ALTER TABLE `attend` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `class`
--

DROP TABLE IF EXISTS `class`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `class` (
  `clid` int NOT NULL AUTO_INCREMENT,
  `coid` int NOT NULL,
  `tid` int NOT NULL,
  `cltime` varchar(40) NOT NULL,
  `place` varchar(30) NOT NULL,
  `student_num` int NOT NULL,
  PRIMARY KEY (`clid`),
  KEY `class_refer_course` (`coid`),
  KEY `class_refer_teacher` (`tid`),
  CONSTRAINT `class_refer_course` FOREIGN KEY (`coid`) REFERENCES `course` (`coid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `class_refer_teacher` FOREIGN KEY (`tid`) REFERENCES `teacher` (`tid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=18 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `class`
--

LOCK TABLES `class` WRITE;
/*!40000 ALTER TABLE `class` DISABLE KEYS */;
INSERT INTO `class` VALUES (1,1,1,'周五123','博东101',50),(2,1,1,'周一678','博西202',28),(3,1,1,'周五678','博东301',12),(6,3,1,'周日21893','博西302',29),(7,4,1,'周二12','博西301',45),(8,5,1,'周四34','博东201',60),(9,6,2,'周三56','博西105',60);
/*!40000 ALTER TABLE `class` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `course`
--

DROP TABLE IF EXISTS `course`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course` (
  `coid` int NOT NULL AUTO_INCREMENT,
  `coname` varchar(20) NOT NULL,
  `textbook` varchar(40) DEFAULT NULL,
  `cocode` varchar(10) NOT NULL,
  `cotype` varchar(20) NOT NULL,
  `semster` varchar(10) NOT NULL,
  `coname_en` varchar(60) NOT NULL,
  `college` varchar(30) NOT NULL,
  `credit` float(2,1) NOT NULL,
  `week_learn_time` int NOT NULL,
  `weight` varchar(10) NOT NULL,
  `pre_learning` varchar(200) NOT NULL,
  `plan` varchar(200) NOT NULL,
  `background` varchar(100) NOT NULL,
  `assessment` varchar(100) NOT NULL,
  `project_info` varchar(100) NOT NULL,
  PRIMARY KEY (`coid`)
) ENGINE=InnoDB AUTO_INCREMENT=29 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `course`
--

LOCK TABLES `course` WRITE;
/*!40000 ALTER TABLE `course` DISABLE KEYS */;
INSERT INTO `course` VALUES (1,'软件需求工程','《软件需求工程实践》','21010211','专业课','秋冬','SRE','计算机学院',4.0,5,'1.0-1.0','软件工程基础、C语言程序设计','需求工程概述、需求获取方法与访谈、用例建模、需求分析与优先级、需求规格说明书编写、需求验证与变更管理、需求管理工具实践。','本课程是软件工程专业的核心专业课，围绕需求获取、需求分析、需求规格说明与需求验证展开，强调工程化方法与团队协作。','平时作业 30%，课程项目 40%，期末考试 30%。','小组项目：围绕一个真实或模拟的软件系统，完成需求获取、需求分析、需求规格说明书编写与需求验证，最终提交需求文档并做原型演示。'),(3,'计算机网络','《网络实践》','2KFJ0211','专业课','秋','NETWORK','计算机学院',2.0,5,'1.0-1.0','C语言程序设计，Java语言程序设计','网络体系结构与OSI/TCP-IP模型、物理层与数据链路层、网络层与路由、传输层TCP/UDP、应用层协议、网络安全基础与实验。','本课程系统讲授计算机网络的基本原理与协议体系，结合实验理解数据的传输、路由与网络应用。','平时作业 20%，实验 40%，期末考试 40%。','课程项目：完成网络抓包与协议分析实验，设计并搭建一个小型局域网，并撰写实验报告。'),(4,'软件测试技术','《软件测试》','21010212','专业课','秋冬','TEST','计算机学院',2.0,4,'1.0-1.0','软件工程基础','测试用例设计、白盒与黑盒测试、单元测试与集成测试、自动化测试与缺陷管理。','软件测试是质量保证的核心环节，本课程以实践驱动，训练学生设计可执行的测试方案。','平时作业 30%，测试实验 30%，课程项目 40%。','小组项目：为一套样例系统编写测试计划、用例并输出缺陷报告。'),(5,'人工智能导论','《人工智能：一种现代的方法》','21010301','专业课','秋冬','AI','计算机学院',3.0,4,'1.0-1.0','程序设计基础、线性代数','搜索与优化、知识表示、机器学习基础、神经网络与深度学习入门。','面向初学者的人工智能通识课程，兼顾原理与实践。','作业 30%，实验 30%，期末项目 40%。','课程项目：基于公开数据集完成一个分类/预测任务并撰写报告。'),(6,'数据库系统原理','《数据库系统概论》','21010302','专业课','秋冬','DB','计算机学院',3.0,4,'1.0-1.0','数据结构、离散数学','关系模型与关系代数、SQL、范式与设计、事务与并发控制、索引与查询优化。','数据库是应用系统的基石，本课程强调理论与工程实践结合。','作业 30%，实验 30%，期末 40%。','课程项目：设计并实现一个小型信息管理系统的数据库。');
/*!40000 ALTER TABLE `course` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `course_rule`
--

DROP TABLE IF EXISTS `course_rule`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_rule` (
  `ruleID` int NOT NULL AUTO_INCREMENT,
  `coid` int NOT NULL,
  `hw_punish_type` char(1) NOT NULL DEFAULT 'N',
  `hw_punish_weight` float(3,2) DEFAULT NULL,
  `total_material_space` int DEFAULT NULL,
  PRIMARY KEY (`ruleID`),
  KEY `rule_refer_course` (`coid`),
  CONSTRAINT `rule_refer_course` FOREIGN KEY (`coid`) REFERENCES `course` (`coid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `course_rule`
--

LOCK TABLES `course_rule` WRITE;
/*!40000 ALTER TABLE `course_rule` DISABLE KEYS */;
INSERT INTO `course_rule` VALUES (1,1,'N',3.00,1073741824),(3,3,'M',9.00,1073741824);
/*!40000 ALTER TABLE `course_rule` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `group_file`
--

DROP TABLE IF EXISTS `group_file`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `group_file` (
  `file_id` int NOT NULL AUTO_INCREMENT,
  `gid` int NOT NULL,
  `clid` int NOT NULL,
  `uploader_sid` int NOT NULL,
  `name` varchar(120) NOT NULL,
  `url` varchar(200) NOT NULL,
  `size` int NOT NULL DEFAULT '0',
  `uploadtime` datetime NOT NULL,
  PRIMARY KEY (`file_id`),
  KEY `idx_group_file_gid` (`gid`,`uploadtime`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `group_file`
--

LOCK TABLES `group_file` WRITE;
/*!40000 ALTER TABLE `group_file` DISABLE KEYS */;
/*!40000 ALTER TABLE `group_file` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `group_post`
--

DROP TABLE IF EXISTS `group_post`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `group_post` (
  `post_id` int NOT NULL AUTO_INCREMENT,
  `gid` int NOT NULL,
  `sid` int NOT NULL,
  `title` varchar(100) NOT NULL,
  `post_date` datetime NOT NULL,
  `frozon` bit(1) NOT NULL,
  `hotness` int DEFAULT '0',
  `content` varchar(500) NOT NULL,
  `name` varchar(20) DEFAULT NULL,
  PRIMARY KEY (`post_id`),
  KEY `gpost_refer_group` (`gid`),
  KEY `gpost_refer_student` (`sid`),
  CONSTRAINT `gpost_refer_group` FOREIGN KEY (`gid`) REFERENCES `study_group` (`gid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `gpost_refer_student` FOREIGN KEY (`sid`) REFERENCES `student` (`sid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=22 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `group_post`
--

LOCK TABLES `group_post` WRITE;
/*!40000 ALTER TABLE `group_post` DISABLE KEYS */;
INSERT INTO `group_post` VALUES (1,1,10001,'软需第一次作业好难啊！','2026-12-07 22:05:32',_binary '\0',0,'2333333333333333好难好难怎么学',NULL),(2,1,10001,'明天要上课吗','2026-12-06 22:05:32',_binary '\0',0,'求问老师明天上不上课xxxxxx',NULL),(4,1,10001,'这是A','2026-12-04 22:05:32',_binary '\0',0,'AAAAAAAAAAAAAAAAAA',NULL);
/*!40000 ALTER TABLE `group_post` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `group_post_floor`
--

DROP TABLE IF EXISTS `group_post_floor`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `group_post_floor` (
  `floor_id` int NOT NULL AUTO_INCREMENT,
  `post_id` int NOT NULL,
  `utype` char(1) NOT NULL,
  `tid` int DEFAULT NULL,
  `taid` int DEFAULT NULL,
  `sid` int DEFAULT NULL,
  `post_date` datetime NOT NULL,
  `content` varchar(500) NOT NULL,
  `ref_fid` int DEFAULT NULL,
  `ref_count` int NOT NULL DEFAULT '0',
  `name` varchar(20) DEFAULT NULL,
  PRIMARY KEY (`floor_id`),
  KEY `gpfloor_refer_floor` (`ref_fid`),
  KEY `gpfloor_refer_post` (`post_id`),
  KEY `gpfloor_refer_teacher` (`tid`),
  KEY `gpfloor_refer_student` (`sid`),
  KEY `gpfloor_refer_ta` (`taid`),
  CONSTRAINT `gpfloor_refer_floor` FOREIGN KEY (`ref_fid`) REFERENCES `group_post_floor` (`floor_id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `gpfloor_refer_post` FOREIGN KEY (`post_id`) REFERENCES `group_post` (`post_id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `gpfloor_refer_student` FOREIGN KEY (`sid`) REFERENCES `student` (`sid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `gpfloor_refer_ta` FOREIGN KEY (`taid`) REFERENCES `ta_assist` (`taid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `gpfloor_refer_teacher` FOREIGN KEY (`tid`) REFERENCES `teacher` (`tid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=12 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `group_post_floor`
--

LOCK TABLES `group_post_floor` WRITE;
/*!40000 ALTER TABLE `group_post_floor` DISABLE KEYS */;
INSERT INTO `group_post_floor` VALUES (1,1,'T',1,NULL,NULL,'2026-12-09 22:05:32','回去认真看看教材怎么说的',NULL,0,NULL),(2,1,'S',NULL,NULL,10001,'2026-12-09 22:05:32','老师我还没买教材',1,0,NULL);
/*!40000 ALTER TABLE `group_post_floor` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `homework`
--

DROP TABLE IF EXISTS `homework`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `homework` (
  `hid` int NOT NULL AUTO_INCREMENT,
  `clid` int NOT NULL,
  `type` char(1) NOT NULL,
  `name` varchar(20) NOT NULL,
  `end_t` datetime NOT NULL,
  `hard_ddl` datetime NOT NULL,
  `begin_t` datetime NOT NULL,
  `punish_weight` float(3,2) NOT NULL,
  `score_face` int NOT NULL DEFAULT '0',
  `score_weight` float(3,2) NOT NULL,
  `finish_number` int NOT NULL DEFAULT '0',
  `url` varchar(200) NOT NULL,
  PRIMARY KEY (`hid`),
  KEY `homework_refer_class` (`clid`),
  CONSTRAINT `homework_refer_class` FOREIGN KEY (`clid`) REFERENCES `class` (`clid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=43 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `homework`
--

LOCK TABLES `homework` WRITE;
/*!40000 ALTER TABLE `homework` DISABLE KEYS */;
INSERT INTO `homework` VALUES (1,1,'O','第1次个人在线作业','2026-12-10 23:59:59','2026-12-12 23:59:59','2026-12-01 08:00:00',3.00,100,0.10,3,'BUwBCMVIGw4W01TUjBRGP6XSfTEAOMTn'),(2,1,'O','第2次个人在线作业','2026-12-13 23:59:59','2026-12-15 23:59:59','2026-12-02 08:00:00',3.00,100,0.10,2,'asCldsDF3Tdadsadhsuide286889dy8s'),(3,1,'O','第3次个人在线作业','2026-12-16 23:59:59','2026-12-18 23:59:59','2026-12-03 08:00:00',3.00,100,0.20,1,'lMBSDJFHGUGzas90asopuHIUADasd87S'),(4,1,'F','第1次个人离线作业','2026-12-18 23:59:59','2026-12-20 23:59:59','2026-12-01 08:00:00',3.00,100,0.30,2,'zLFncwZjW8MhSOSfAiCGbNQyg1UjTdEX'),(5,1,'G','第1次小组作业','2026-12-20 23:59:59','2026-12-22 23:59:59','2026-12-01 08:00:00',3.00,100,0.30,1,'SDINYWEUIY3NS3Y8yna8sdysdIIIw7Y3'),(6,2,'O','第2——1次个人在线作业','2026-12-14 23:59:59','2026-12-16 23:59:59','2026-12-04 08:00:00',3.00,100,0.30,2,'OI7B6sjduYaiusySHS8D687687s8s68L'),(7,3,'O','第3——1次个人在线作业','2026-12-17 23:59:59','2026-12-19 23:59:59','2026-12-05 08:00:00',3.00,100,0.30,2,'PSAN8787n8wonLnwue88ey287ey72ey8');
/*!40000 ALTER TABLE `homework` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `homework_post`
--

DROP TABLE IF EXISTS `homework_post`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `homework_post` (
  `post_id` int NOT NULL AUTO_INCREMENT,
  `coid` int NOT NULL,
  `tid` int NOT NULL,
  `title` varchar(100) NOT NULL,
  `post_date` datetime NOT NULL,
  `frozon` bit(1) NOT NULL,
  `hotness` int DEFAULT '0',
  `content` varchar(500) NOT NULL,
  `name` varchar(20) DEFAULT NULL,
  PRIMARY KEY (`post_id`),
  KEY `hpost_refer_course` (`coid`),
  KEY `hpost_refer_teacher` (`tid`),
  CONSTRAINT `hpost_refer_course` FOREIGN KEY (`coid`) REFERENCES `course` (`coid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `hpost_refer_teacher` FOREIGN KEY (`tid`) REFERENCES `teacher` (`tid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=17 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `homework_post`
--

LOCK TABLES `homework_post` WRITE;
/*!40000 ALTER TABLE `homework_post` DISABLE KEYS */;
INSERT INTO `homework_post` VALUES (1,1,1,'第一次作业讨论','2026-12-07 22:05:32',_binary '\0',0,'请学术一点',NULL),(2,1,1,'第二次作业','2026-12-06 22:05:32',_binary '\0',0,'请认真一点',NULL),(11,1,1,'你是','2026-12-05 10:51:03',_binary '\0',0,'很好','教师'),(12,1,1,'asd ','2026-12-05 19:41:30',_binary '\0',0,'asdas dfasgsd','教师'),(13,3,1,'我去饿呼呼','2026-12-09 08:40:19',_binary '',0,'请问请问hi Ohio i后iv','教师'),(16,1,1,'作业','2026-12-09 08:47:05',_binary '',0,'作业','教师');
/*!40000 ALTER TABLE `homework_post` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `homework_post_floor`
--

DROP TABLE IF EXISTS `homework_post_floor`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `homework_post_floor` (
  `floor_id` int NOT NULL AUTO_INCREMENT,
  `post_id` int NOT NULL,
  `utype` char(1) NOT NULL,
  `tid` int DEFAULT NULL,
  `taid` int DEFAULT NULL,
  `sid` int DEFAULT NULL,
  `post_date` datetime NOT NULL,
  `content` varchar(500) NOT NULL,
  `ref_fid` int DEFAULT NULL,
  `ref_count` int NOT NULL DEFAULT '0',
  `name` varchar(20) DEFAULT NULL,
  PRIMARY KEY (`floor_id`),
  KEY `hpfloor_refer_floor` (`ref_fid`),
  KEY `hpfloor_refer_post` (`post_id`),
  KEY `hpfloor_refer_teacher` (`tid`),
  KEY `hpfloor_refer_student` (`sid`),
  KEY `hpfloor_refer_ta` (`taid`),
  CONSTRAINT `hpfloor_refer_floor` FOREIGN KEY (`ref_fid`) REFERENCES `homework_post_floor` (`floor_id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `hpfloor_refer_post` FOREIGN KEY (`post_id`) REFERENCES `homework_post` (`post_id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `hpfloor_refer_student` FOREIGN KEY (`sid`) REFERENCES `student` (`sid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `hpfloor_refer_ta` FOREIGN KEY (`taid`) REFERENCES `ta_assist` (`taid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `hpfloor_refer_teacher` FOREIGN KEY (`tid`) REFERENCES `teacher` (`tid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `homework_post_floor`
--

LOCK TABLES `homework_post_floor` WRITE;
/*!40000 ALTER TABLE `homework_post_floor` DISABLE KEYS */;
INSERT INTO `homework_post_floor` VALUES (1,1,'S',NULL,NULL,10001,'2026-12-09 22:05:32','第一小题什么意思',NULL,0,NULL),(2,1,'S',NULL,NULL,10001,'2026-12-09 22:05:32','AAAAXXXXX',1,0,NULL);
/*!40000 ALTER TABLE `homework_post_floor` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `homework_remind_log`
--

DROP TABLE IF EXISTS `homework_remind_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `homework_remind_log` (
  `hid` int NOT NULL,
  `sid` int NOT NULL,
  `kind` varchar(16) NOT NULL DEFAULT 'deadline',
  `sent_at` datetime NOT NULL,
  PRIMARY KEY (`hid`,`sid`,`kind`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `homework_remind_log`
--

LOCK TABLES `homework_remind_log` WRITE;
/*!40000 ALTER TABLE `homework_remind_log` DISABLE KEYS */;
/*!40000 ALTER TABLE `homework_remind_log` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `hw_result`
--

DROP TABLE IF EXISTS `hw_result`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `hw_result` (
  `rid` int NOT NULL AUTO_INCREMENT,
  `hid` int NOT NULL,
  `sid` int NOT NULL,
  `type` char(1) NOT NULL,
  `uploadtime` datetime DEFAULT NULL,
  `ifcorrected` bit(1) NOT NULL DEFAULT b'0',
  `score` int NOT NULL DEFAULT '0',
  `comment` varchar(200) NOT NULL DEFAULT '',
  `url` varchar(200) NOT NULL DEFAULT '',
  PRIMARY KEY (`rid`),
  KEY `hresult_refer_student` (`sid`),
  KEY `hresult_refer_homework` (`hid`),
  CONSTRAINT `hresult_refer_homework` FOREIGN KEY (`hid`) REFERENCES `homework` (`hid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `hresult_refer_student` FOREIGN KEY (`sid`) REFERENCES `student` (`sid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=38 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `hw_result`
--

LOCK TABLES `hw_result` WRITE;
/*!40000 ALTER TABLE `hw_result` DISABLE KEYS */;
INSERT INTO `hw_result` VALUES (1,1,10001,'O','2026-12-10 22:26:35',_binary '',50,'自动化测试评语','Q.XML'),(9,5,10001,'G','2026-12-08 22:05:32',_binary '\0',0,'','al.rar'),(11,6,10001,'O','2026-12-08 22:05:32',_binary '\0',0,'','I.XML'),(13,7,10001,'O','2026-12-08 22:05:32',_binary '\0',0,'','P.XML');
/*!40000 ALTER TABLE `hw_result` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `hw_score_item`
--

DROP TABLE IF EXISTS `hw_score_item`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `hw_score_item` (
  `rid` int NOT NULL,
  `item_id` int NOT NULL,
  `score` decimal(6,2) DEFAULT NULL,
  `level_label` varchar(20) NOT NULL DEFAULT '',
  `comment` varchar(200) NOT NULL DEFAULT '',
  `updated_at` datetime DEFAULT NULL,
  PRIMARY KEY (`rid`,`item_id`),
  KEY `idx_hw_score_item_item` (`item_id`),
  CONSTRAINT `fk_hw_score_item_item` FOREIGN KEY (`item_id`) REFERENCES `rubric_item` (`item_id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_hw_score_item_result` FOREIGN KEY (`rid`) REFERENCES `hw_result` (`rid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `hw_score_item`
--

LOCK TABLES `hw_score_item` WRITE;
/*!40000 ALTER TABLE `hw_score_item` DISABLE KEYS */;
/*!40000 ALTER TABLE `hw_score_item` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `material`
--

DROP TABLE IF EXISTS `material`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `material` (
  `mid` int NOT NULL AUTO_INCREMENT,
  `father` int DEFAULT '0',
  `type` varchar(10) NOT NULL,
  `name` varchar(60) NOT NULL,
  `size` int NOT NULL,
  `uploadtime` datetime DEFAULT NULL,
  `url` varchar(200) DEFAULT NULL,
  `tid` int NOT NULL,
  `coid` int NOT NULL,
  `download` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`mid`),
  KEY `material_refer_teacher` (`tid`),
  KEY `material_refer_course` (`coid`),
  KEY `material_refer_fatherdir` (`father`),
  CONSTRAINT `material_refer_course` FOREIGN KEY (`coid`) REFERENCES `course` (`coid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `material_refer_fatherdir` FOREIGN KEY (`father`) REFERENCES `material` (`mid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `material_refer_teacher` FOREIGN KEY (`tid`) REFERENCES `teacher` (`tid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=49 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `material`
--

LOCK TABLES `material` WRITE;
/*!40000 ALTER TABLE `material` DISABLE KEYS */;
INSERT INTO `material` VALUES (30,NULL,'ROOT','根目录',0,'2026-12-04 15:51:25',NULL,1,1,0),(37,NULL,'ROOT','根目录',0,'2026-12-05 10:48:09',NULL,1,3,0),(38,30,'OTHER','E-R图.vsdx',42382,'2026-12-05 10:48:29','Usvh1qccZaH6BPpvli9OgthaEiGyhfzI',1,1,0),(40,NULL,'ROOT','根目录',0,'2026-12-05 10:55:59',NULL,1,4,0),(41,NULL,'ROOT','根目录',0,'2026-12-05 10:56:06',NULL,1,5,0),(42,NULL,'ROOT','根目录',0,'2026-12-09 09:23:49',NULL,1,6,0),(45,NULL,'ROOT','根目录',0,'2026-12-10 22:21:11',NULL,2,6,0);
/*!40000 ALTER TABLE `material` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `material_statics`
--

DROP TABLE IF EXISTS `material_statics`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `material_statics` (
  `coid` int NOT NULL,
  `tid` int NOT NULL,
  `total` int NOT NULL,
  `t_word_usage` int NOT NULL DEFAULT '0',
  `t_video_usage` int NOT NULL DEFAULT '0',
  `t_audio_usage` int NOT NULL DEFAULT '0',
  `t_other_usage` int NOT NULL DEFAULT '0',
  `left_count` int NOT NULL DEFAULT '0',
  KEY `ms_refer_teacher` (`tid`),
  KEY `ms_refer_course` (`coid`),
  CONSTRAINT `ms_refer_course` FOREIGN KEY (`coid`) REFERENCES `course` (`coid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `ms_refer_teacher` FOREIGN KEY (`tid`) REFERENCES `teacher` (`tid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `material_statics`
--

LOCK TABLES `material_statics` WRITE;
/*!40000 ALTER TABLE `material_statics` DISABLE KEYS */;
/*!40000 ALTER TABLE `material_statics` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `message`
--

DROP TABLE IF EXISTS `message`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `message` (
  `mid` int NOT NULL AUTO_INCREMENT,
  `refer_mid` int DEFAULT NULL,
  `fromid` int DEFAULT NULL,
  `toid` int DEFAULT NULL,
  `fromtype` int DEFAULT NULL,
  `totype` int DEFAULT NULL,
  `mdate` datetime NOT NULL,
  `content` varchar(200) NOT NULL,
  `title` varchar(40) NOT NULL,
  `ifread` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`mid`),
  KEY `rmid_refer_mid` (`refer_mid`),
  CONSTRAINT `rmid_refer_mid` FOREIGN KEY (`refer_mid`) REFERENCES `message` (`mid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=19 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `message`
--

LOCK TABLES `message` WRITE;
/*!40000 ALTER TABLE `message` DISABLE KEYS */;
INSERT INTO `message` VALUES (1,NULL,10001,1,0,1,'2026-12-08 22:05:32','老师我忘记密码了','老师求重置密码',_binary ''),(2,1,1,10001,1,0,'2026-12-07 22:05:32','那你是怎么发我信息的？','蛤蛤蛤？',_binary ''),(3,2,10001,1,0,1,'2026-12-06 22:05:32','啊 对哦','23333',_binary '');
/*!40000 ALTER TABLE `message` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `passby_message`
--

DROP TABLE IF EXISTS `passby_message`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `passby_message` (
  `pmid` int NOT NULL AUTO_INCREMENT,
  `email` varchar(100) NOT NULL,
  `message` varchar(500) NOT NULL,
  PRIMARY KEY (`pmid`)
) ENGINE=InnoDB AUTO_INCREMENT=14 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `passby_message`
--

LOCK TABLES `passby_message` WRITE;
/*!40000 ALTER TABLE `passby_message` DISABLE KEYS */;
INSERT INTO `passby_message` VALUES (1,'a@b.com','测试留言TT'),(12,'test@example.com','自动化测试留言'),(13,'test@example.com','自动化测试留言');
/*!40000 ALTER TABLE `passby_message` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `rubric`
--

DROP TABLE IF EXISTS `rubric`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rubric` (
  `rid` int NOT NULL AUTO_INCREMENT,
  `hid` int NOT NULL,
  `name` varchar(80) NOT NULL DEFAULT '',
  `total_score` int NOT NULL DEFAULT '100',
  `description` varchar(255) NOT NULL DEFAULT '',
  `created_by` int DEFAULT NULL,
  `created_at` datetime NOT NULL,
  `updated_at` datetime DEFAULT NULL,
  PRIMARY KEY (`rid`),
  UNIQUE KEY `uk_rubric_hid` (`hid`),
  CONSTRAINT `fk_rubric_homework` FOREIGN KEY (`hid`) REFERENCES `homework` (`hid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `rubric`
--

LOCK TABLES `rubric` WRITE;
/*!40000 ALTER TABLE `rubric` DISABLE KEYS */;
/*!40000 ALTER TABLE `rubric` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `rubric_item`
--

DROP TABLE IF EXISTS `rubric_item`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rubric_item` (
  `item_id` int NOT NULL AUTO_INCREMENT,
  `rid` int NOT NULL,
  `name` varchar(80) NOT NULL,
  `max_score` decimal(6,2) NOT NULL DEFAULT '10.00',
  `weight` decimal(6,2) NOT NULL DEFAULT '1.00',
  `levels_json` varchar(2000) NOT NULL DEFAULT '',
  `sort_no` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`item_id`),
  KEY `idx_rubric_item_rid` (`rid`),
  CONSTRAINT `fk_rubric_item_rubric` FOREIGN KEY (`rid`) REFERENCES `rubric` (`rid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=19 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `rubric_item`
--

LOCK TABLES `rubric_item` WRITE;
/*!40000 ALTER TABLE `rubric_item` DISABLE KEYS */;
/*!40000 ALTER TABLE `rubric_item` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `student`
--

DROP TABLE IF EXISTS `student`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `student` (
  `sid` int NOT NULL AUTO_INCREMENT,
  `username` varchar(20) NOT NULL,
  `password` varchar(32) NOT NULL,
  `verified_email` bit(1) NOT NULL,
  `verified_phone` bit(1) NOT NULL,
  PRIMARY KEY (`sid`)
) ENGINE=InnoDB AUTO_INCREMENT=20004 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `student`
--

LOCK TABLES `student` WRITE;
/*!40000 ALTER TABLE `student` DISABLE KEYS */;
INSERT INTO `student` VALUES (10001,'2414500055','2414500055',_binary '',_binary ''),(10002,'2414500056','2414500056',_binary '\0',_binary '\0');
/*!40000 ALTER TABLE `student` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `student_info`
--

DROP TABLE IF EXISTS `student_info`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `student_info` (
  `sid` int NOT NULL,
  `name` varchar(20) NOT NULL,
  `gender` char(1) NOT NULL,
  `phone` varchar(20) DEFAULT NULL,
  `email` varchar(50) DEFAULT NULL,
  `college` varchar(30) NOT NULL,
  `major` varchar(30) NOT NULL,
  KEY `sinfo_refer_student` (`sid`),
  CONSTRAINT `sinfo_refer_student` FOREIGN KEY (`sid`) REFERENCES `student` (`sid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `student_info`
--

LOCK TABLES `student_info` WRITE;
/*!40000 ALTER TABLE `student_info` DISABLE KEYS */;
INSERT INTO `student_info` VALUES (10001,'学生','F','13800000000',NULL,'计算机学院','软件工程'),(10002,'李明','M','13800000002','liming@example.com','计算机学院','软件工程');
/*!40000 ALTER TABLE `student_info` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `study_group`
--

DROP TABLE IF EXISTS `study_group`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `study_group` (
  `gid` int NOT NULL AUTO_INCREMENT,
  `clid` int NOT NULL,
  `gname` varchar(20) NOT NULL,
  `teamleader_id` int NOT NULL,
  PRIMARY KEY (`gid`),
  KEY `group_refer_class` (`clid`),
  KEY `group_refer_student` (`teamleader_id`),
  CONSTRAINT `group_refer_class` FOREIGN KEY (`clid`) REFERENCES `class` (`clid`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `group_refer_student` FOREIGN KEY (`teamleader_id`) REFERENCES `student` (`sid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=10 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `study_group`
--

LOCK TABLES `study_group` WRITE;
/*!40000 ALTER TABLE `study_group` DISABLE KEYS */;
INSERT INTO `study_group` VALUES (1,1,'CL1G1菊花队',10001),(9,6,'CL6G1桂花队',10002);
/*!40000 ALTER TABLE `study_group` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ta_assist`
--

DROP TABLE IF EXISTS `ta_assist`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ta_assist` (
  `taid` int NOT NULL AUTO_INCREMENT,
  `clid` int NOT NULL,
  `username` varchar(20) NOT NULL,
  `password` varchar(32) NOT NULL,
  PRIMARY KEY (`taid`),
  KEY `ta_refer_class` (`clid`),
  CONSTRAINT `ta_refer_class` FOREIGN KEY (`clid`) REFERENCES `class` (`clid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ta_assist`
--

LOCK TABLES `ta_assist` WRITE;
/*!40000 ALTER TABLE `ta_assist` DISABLE KEYS */;
INSERT INTO `ta_assist` VALUES (1,9,'zhujiao','123456');
/*!40000 ALTER TABLE `ta_assist` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ta_info`
--

DROP TABLE IF EXISTS `ta_info`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ta_info` (
  `taid` int NOT NULL,
  `name` varchar(20) NOT NULL,
  `gender` char(1) NOT NULL,
  `id` varchar(11) NOT NULL,
  `college` varchar(30) NOT NULL,
  `major` varchar(30) NOT NULL,
  `phone` varchar(20) DEFAULT NULL,
  `email` varchar(50) DEFAULT NULL,
  KEY `tainfo_refer_ta` (`taid`),
  CONSTRAINT `tainfo_refer_ta` FOREIGN KEY (`taid`) REFERENCES `ta_assist` (`taid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ta_info`
--

LOCK TABLES `ta_info` WRITE;
/*!40000 ALTER TABLE `ta_info` DISABLE KEYS */;
INSERT INTO `ta_info` VALUES (1,'助教','M','','计算机学院','软件工程','13800000003','zhujiao@example.com');
/*!40000 ALTER TABLE `ta_info` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `ta_permission`
--

DROP TABLE IF EXISTS `ta_permission`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ta_permission` (
  `clid` int NOT NULL,
  `p_ma_upload` bit(1) NOT NULL,
  `p_ma_modify` bit(1) NOT NULL,
  `p_ma_delete` bit(1) NOT NULL,
  `p_hw_deliver` bit(1) NOT NULL,
  `p_hw_modify` bit(1) NOT NULL,
  `p_hw_review` bit(1) NOT NULL,
  `p_BBS_reply` bit(1) NOT NULL,
  `p_nt_deliver` bit(1) NOT NULL,
  `p_nt_modify` bit(1) NOT NULL,
  `p_nt_delete` bit(1) NOT NULL,
  `p_ta_info` bit(1) NOT NULL,
  KEY `tapermiss_refer_class` (`clid`),
  CONSTRAINT `tapermiss_refer_class` FOREIGN KEY (`clid`) REFERENCES `class` (`clid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ta_permission`
--

LOCK TABLES `ta_permission` WRITE;
/*!40000 ALTER TABLE `ta_permission` DISABLE KEYS */;
INSERT INTO `ta_permission` VALUES (1,_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '',_binary '',_binary '\0',_binary '\0',_binary '\0'),(2,_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '',_binary '',_binary '\0',_binary '\0',_binary '\0'),(3,_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '',_binary '',_binary '\0',_binary '\0',_binary '\0'),(6,_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '',_binary '',_binary '\0',_binary '\0',_binary '\0'),(7,_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '',_binary '',_binary '\0',_binary '\0',_binary '\0'),(8,_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '',_binary '',_binary '\0',_binary '\0',_binary '\0'),(9,_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '\0',_binary '',_binary '',_binary '\0',_binary '\0',_binary '\0');
/*!40000 ALTER TABLE `ta_permission` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `teacher`
--

DROP TABLE IF EXISTS `teacher`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `teacher` (
  `tid` int NOT NULL AUTO_INCREMENT,
  `username` varchar(20) NOT NULL,
  `password` varchar(32) NOT NULL,
  `verified_email` bit(1) NOT NULL,
  `verified_phone` bit(1) NOT NULL,
  `name` varchar(20) DEFAULT NULL,
  `gender` char(1) DEFAULT NULL,
  `phone` varchar(20) DEFAULT NULL,
  `email` varchar(50) DEFAULT NULL,
  `college` varchar(30) DEFAULT NULL,
  `department` varchar(30) DEFAULT NULL,
  `position` varchar(20) DEFAULT NULL,
  `education` varchar(20) DEFAULT NULL,
  `direction` varchar(30) DEFAULT NULL,
  `past_evaluation` varchar(100) DEFAULT NULL,
  `desc_achive` varchar(200) DEFAULT NULL,
  `desc_teach_type` varchar(100) DEFAULT NULL,
  `desc_publish` varchar(100) DEFAULT NULL,
  `desc_honor` varchar(100) DEFAULT NULL,
  `desc_more` varchar(100) DEFAULT NULL,
  PRIMARY KEY (`tid`)
) ENGINE=InnoDB AUTO_INCREMENT=14 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `teacher`
--

LOCK TABLES `teacher` WRITE;
/*!40000 ALTER TABLE `teacher` DISABLE KEYS */;
INSERT INTO `teacher` VALUES (1,'jiaoshi','123456',_binary '\0',_binary '\0','教师','M',NULL,NULL,'计算机学院','软件工程','讲师','博士','软件工程','良好','无','认真','无','无','无'),(2,'jiaoshi2','123456',_binary '\0',_binary '\0','张老师','F','13800000002','jiaoshi2@example.com','计算机学院','软件工程','副教授','博士',NULL,NULL,NULL,NULL,NULL,NULL,NULL);
/*!40000 ALTER TABLE `teacher` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `teacher_info`
--

DROP TABLE IF EXISTS `teacher_info`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `teacher_info` (
  `tid` int NOT NULL,
  `name` varchar(20) NOT NULL,
  `gender` char(1) NOT NULL,
  `phone` varchar(20) DEFAULT NULL,
  `email` varchar(50) DEFAULT NULL,
  `college` varchar(30) NOT NULL,
  `department` varchar(30) NOT NULL,
  `position` varchar(20) NOT NULL,
  `education` varchar(20) NOT NULL,
  `direction` varchar(30) NOT NULL,
  `past_evaluation` varchar(100) NOT NULL,
  `desc_achive` varchar(200) NOT NULL,
  `desc_teach_type` varchar(100) NOT NULL,
  `desc_publish` varchar(100) NOT NULL,
  `desc_honor` varchar(100) NOT NULL,
  `desc_more` varchar(100) NOT NULL,
  KEY `tinfo_refer_teacher` (`tid`),
  CONSTRAINT `tinfo_refer_teacher` FOREIGN KEY (`tid`) REFERENCES `teacher` (`tid`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `teacher_info`
--

LOCK TABLES `teacher_info` WRITE;
/*!40000 ALTER TABLE `teacher_info` DISABLE KEYS */;
/*!40000 ALTER TABLE `teacher_info` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `teacher_intro`
--

DROP TABLE IF EXISTS `teacher_intro`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `teacher_intro` (
  `tid` int NOT NULL,
  `name` varchar(20) NOT NULL,
  `gender` char(1) NOT NULL DEFAULT 'M',
  `phone` varchar(20) DEFAULT NULL,
  `email` varchar(50) DEFAULT NULL,
  `college` varchar(30) NOT NULL DEFAULT '',
  `department` varchar(30) NOT NULL DEFAULT '',
  `position` varchar(20) NOT NULL DEFAULT '',
  `education` varchar(20) NOT NULL DEFAULT '',
  `direction` varchar(30) NOT NULL DEFAULT '',
  `past_evaluation` varchar(100) NOT NULL DEFAULT '',
  `desc_achive` varchar(200) NOT NULL DEFAULT '',
  `desc_teach_type` varchar(100) NOT NULL DEFAULT '',
  `desc_publish` varchar(100) NOT NULL DEFAULT '',
  `desc_honor` varchar(100) NOT NULL DEFAULT '',
  `desc_more` varchar(100) NOT NULL DEFAULT '',
  PRIMARY KEY (`tid`),
  UNIQUE KEY `uk_teacher_intro_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `teacher_intro`
--

LOCK TABLES `teacher_intro` WRITE;
/*!40000 ALTER TABLE `teacher_intro` DISABLE KEYS */;
INSERT INTO `teacher_intro` VALUES (101,'邢卫','M','0571-87951234','xingwei@zju.edu.cn','计算机科学与技术学院','计算机系','副教授','硕士','计算机网络、多媒体及网络流传输技术','优秀','作为课题负责人、技术负责人或主要骨干，承担和参与国家自然科学基金、国家863计划、国家科技支撑计划、浙江省重大科技攻关等多项科研项目。','讲授与案例相结合，注重网络与多媒体系统的动手实践','《计算机网络原理与实验教程》','浙江省科技进步二等奖','打好基础、多动手做实验，把网络知识真正用到系统中。'),(102,'刘玉生','M','0571-87951235','liuyusheng@zju.edu.cn','计算机科学与技术学院','CAD实验室','教授','博士','复杂产品多域耦合建模、机电一体化系统级模型集成','优秀','主持基于SysML的复杂产品多域耦合自动建模技术、设计与分析机电一体化的系统级模型集成等研究项目。','以项目驱动教学，强调建模能力与系统设计思维','《复杂产品系统建模与仿真》','国家级教学成果二等奖','学会用模型表达设计思想，是成为优秀工程师的第一步。'),(103,'林海','M','0571-87951236','linhai@zju.edu.cn','计算机科学与技术学院','CAD实验室','教授','博士','科学计算可视化、体数据可视化、高分辨率投影显示','优秀','承担OFJG、可伸缩的高分辨率投影显示技术、气象体数据可视化、基于网络的医学体数据可视化、基于Web的体数据可视化及其应用等研究项目。','面向可视化前沿，注重图形图像编程与实验','《科学计算可视化导论》','教育部科技进步一等奖','保持好奇心，把复杂的数据变成看得懂的图像。'),(104,'金波','M','0571-87951237','jinbo@zju.edu.cn','计算机科学与技术学院','软件工程系','教授','博士','软件开发技术、软件工程、项目管理与过程改进','优秀','长期从事嵌入式系统研发，对软件产品项目管理、成本控制、质量认证、过程监理与价值评估有深入研究；主持研制“数据流、视频流和音频流三合一”的电信级多媒体通信平台。','结合工程案例，强调质量意识与过程管理','《软件项目管理与质量保证》','国家部级科技进步一等奖','工程能力来自规范与积累，认真对待每一个项目。');
/*!40000 ALTER TABLE `teacher_intro` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `timetable_entry`
--

DROP TABLE IF EXISTS `timetable_entry`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `timetable_entry` (
  `id` int NOT NULL AUTO_INCREMENT,
  `owner_type` varchar(10) NOT NULL,
  `owner_id` int NOT NULL,
  `course_name` varchar(60) NOT NULL,
  `teacher_name` varchar(20) NOT NULL DEFAULT '',
  `class_name` varchar(40) NOT NULL DEFAULT '',
  `classroom` varchar(40) NOT NULL DEFAULT '',
  `credits` decimal(4,1) NOT NULL DEFAULT '0.0',
  `day_of_week` tinyint NOT NULL DEFAULT '1',
  `start_section` tinyint NOT NULL DEFAULT '1',
  `end_section` tinyint NOT NULL DEFAULT '2',
  `start_week` tinyint NOT NULL DEFAULT '1',
  `end_week` tinyint NOT NULL DEFAULT '16',
  `week_type` varchar(6) NOT NULL DEFAULT 'all',
  `source` varchar(10) NOT NULL DEFAULT 'manual',
  `created_at` datetime DEFAULT NULL,
  `updated_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_timetable_owner` (`owner_type`,`owner_id`)
) ENGINE=InnoDB AUTO_INCREMENT=180 DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `timetable_entry`
--

LOCK TABLES `timetable_entry` WRITE;
/*!40000 ALTER TABLE `timetable_entry` DISABLE KEYS */;
INSERT INTO `timetable_entry` VALUES (139,'teacher',1,'软件需求工程','教师','软件需求工程1班','博西101',4.0,1,1,2,1,16,'all','manual','2026-12-03 16:10:50','2026-12-03 16:10:50'),(140,'teacher',1,'软件需求工程','教师','软件需求工程2班','博西203',4.0,3,3,4,1,16,'all','manual','2026-12-03 16:10:50','2026-12-03 16:10:50'),(141,'teacher',1,'软件需求工程','教师','软件需求工程3班','博东305',4.0,5,5,6,1,16,'all','manual','2026-12-03 16:10:50','2026-12-03 16:10:50'),(142,'teacher',1,'茶与自然','教师','茶与自然1班','博东101',1.0,2,3,4,1,16,'all','manual','2026-12-03 16:10:50','2026-12-03 16:10:50'),(143,'teacher',1,'茶与自然','教师','茶与自然2班','博西202',1.0,4,5,6,1,16,'all','manual','2026-12-03 16:10:50','2026-12-03 16:10:50'),(144,'teacher',1,'计算机网络','教师','计算机网络1班','博东401',2.0,1,7,8,1,16,'all','manual','2026-12-03 16:10:50','2026-12-03 16:10:50'),(145,'teacher',1,'软件测试技术','教师','软件测试技术1班','博西301',3.0,2,1,2,1,16,'all','manual','2026-12-03 16:10:50','2026-12-03 16:10:50'),(146,'teacher',1,'人工智能导论','教师','人工智能导论1班','博东201',2.0,4,3,4,1,16,'all','manual','2026-12-03 16:10:50','2026-12-03 16:10:50'),(147,'teacher',2,'数据库系统原理','张老师','数据库系统原理1班','博西105',3.0,3,5,6,1,16,'all','manual','2026-12-03 16:10:50','2026-12-03 16:10:50'),(152,'student',10002,'数据库系统原理','张老师','数据库系统原理1班','博西105',3.0,3,5,6,1,16,'all','manual','2026-12-03 16:10:50','2026-12-03 16:10:50'),(153,'student',10001,'数据挖掘','张久杰,陈静','','博西201',3.0,1,1,2,7,10,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(154,'student',10001,'数据挖掘','张久杰,陈静','','博西113',3.0,1,1,4,11,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(155,'student',10001,'数据挖掘','张久杰,陈静','','博西113',3.0,1,3,4,7,10,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(156,'student',10001,'计算机组成原理','米红波','','博西202',3.0,1,5,6,1,4,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(157,'student',10001,'形势与政策Ⅴ','马志伟','','博西204',0.3,1,5,6,5,7,'odd','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(158,'student',10001,'形势与政策Ⅴ','马志伟','','博西204',0.3,1,5,6,8,9,'odd','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(159,'student',10001,'大数据处理技术','马钰松','','信息学院博西207',4.0,1,7,8,1,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(160,'student',10001,'数据挖掘','张久杰,陈静','','博西202',3.0,2,1,2,7,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(161,'student',10001,'习近平新时代中国特色社会主义思想概论','刘文耀','','博400',3.0,2,3,4,1,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(162,'student',10001,'软件工程','李吉孝,祁宏伟','','博西203',3.0,2,5,6,1,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(163,'student',10001,'计算机网络','李学宝','','博西202',3.0,2,7,8,1,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(164,'student',10001,'软件工程','祁宏伟,李吉孝','','信息学院博西207',3.0,3,1,2,1,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(165,'student',10001,'大数据处理技术','马钰松','','博西113',4.0,3,3,4,1,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(166,'student',10001,'计算机组成原理','米红波','','博东102',3.0,3,5,6,1,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(167,'student',10001,'计算机网络','李学宝','','博西108',3.0,3,7,8,1,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(168,'student',10001,'数值分析','代金华,赵嘉丽','','博西109机房',3.0,4,3,4,1,15,'odd','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(169,'student',10001,'习近平新时代中国特色社会主义思想概论','刘文耀','','博东305',3.0,4,3,4,2,16,'even','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(170,'student',10001,'数据挖掘','张久杰,陈静','','博西202',3.0,4,5,6,7,8,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(171,'student',10001,'数值分析','代金华,赵嘉丽','','博西304',3.0,5,3,4,1,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46'),(172,'student',10001,'大数据处理技术','马钰松','','信息学院博西207',4.0,5,5,6,1,16,'all','jwglxt','2026-12-04 15:06:46','2026-12-04 15:06:46');
/*!40000 ALTER TABLE `timetable_entry` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `timetable_setting`
--

DROP TABLE IF EXISTS `timetable_setting`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `timetable_setting` (
  `owner_type` varchar(10) NOT NULL,
  `owner_id` int NOT NULL,
  `term_start` date DEFAULT NULL,
  `total_weeks` int NOT NULL DEFAULT '18',
  `updated_at` datetime DEFAULT NULL,
  `school_key` varchar(40) DEFAULT NULL,
  PRIMARY KEY (`owner_type`,`owner_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `timetable_setting`
--

LOCK TABLES `timetable_setting` WRITE;
/*!40000 ALTER TABLE `timetable_setting` DISABLE KEYS */;
INSERT INTO `timetable_setting` VALUES ('student',10001,'2026-11-23',16,'2026-12-10 22:06:37','btsfxy'),('student',10002,'2026-11-23',16,'2026-12-10 22:05:32',NULL),('teacher',1,'2026-09-01',18,'2026-12-10 22:27:20',NULL),('teacher',2,'2026-11-23',16,'2026-12-10 22:05:32',NULL);
/*!40000 ALTER TABLE `timetable_setting` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `timetable_sync_token`
--

DROP TABLE IF EXISTS `timetable_sync_token`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `timetable_sync_token` (
  `token` varchar(32) NOT NULL,
  `owner_type` varchar(10) NOT NULL,
  `owner_id` int NOT NULL,
  `expires_at` datetime NOT NULL,
  PRIMARY KEY (`token`),
  KEY `idx_sync_token_owner` (`owner_type`,`owner_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `timetable_sync_token`
--

LOCK TABLES `timetable_sync_token` WRITE;
/*!40000 ALTER TABLE `timetable_sync_token` DISABLE KEYS */;
INSERT INTO `timetable_sync_token` VALUES ('OPUPe0nxjOQv3YRmdp3p5PZc','teacher',1,'2026-12-10 22:56:35'),('PYKDZqwYnQDxyHj08LnABpT6','student',10001,'2026-12-05 11:17:43');
/*!40000 ALTER TABLE `timetable_sync_token` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-10 22:36:04
