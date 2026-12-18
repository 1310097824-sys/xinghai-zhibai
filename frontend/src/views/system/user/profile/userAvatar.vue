<template>
  <div class="user-info-head" @click="editCropper()">
    <img :src="options.img" title="点击上传头像" class="img-circle img-lg" />
    <el-dialog :title="title" v-model="open" width="800px" append-to-body @opened="modalOpened" @close="closeDialog">
      <el-row>
        <el-col :xs="24" :md="12" :style="{ height: '350px' }">
          <vue-cropper
            ref="cropper"
            :img="options.img"
            :info="true"
            :autoCrop="options.autoCrop"
            :autoCropWidth="options.autoCropWidth"
            :autoCropHeight="options.autoCropHeight"
            :fixedBox="options.fixedBox"
            :outputType="options.outputType"
            @realTime="realTime"
            v-if="visible"
          />
        </el-col>
        <el-col :xs="24" :md="12" class="avatar-right-col">
          <div class="avatar-upload-preview">
            <img :src="options.previews.url" :style="options.previews.img" />
          </div>
          <div class="prev-avatar-box" v-if="prevAvatar">
            <div class="prev-avatar-label">上一张头像</div>
            <img :src="prevAvatar" class="prev-avatar-img" @error="onPrevAvatarError" />
            <div v-if="prevAvatarInvalid" class="prev-avatar-tip">旧头像文件已不存在，请重新上传一次后即可切换</div>
            <el-button v-else size="small" type="warning" @click="usePrevAvatar">切回上一张</el-button>
          </div>
        </el-col>
      </el-row>
      <br />
      <el-row>
        <el-col :lg="2" :md="2">
          <el-upload
            action="#"
            :http-request="requestUpload"
            :show-file-list="false"
            :before-upload="beforeUpload"
          >
            <el-button>
              选择
              <el-icon class="el-icon--right"><Upload /></el-icon>
            </el-button>
          </el-upload>
        </el-col>
        <el-col :lg="{ span: 1, offset: 2 }" :md="2">
          <el-button icon="Plus" @click="changeScale(1)"></el-button>
        </el-col>
        <el-col :lg="{ span: 1, offset: 1 }" :md="2">
          <el-button icon="Minus" @click="changeScale(-1)"></el-button>
        </el-col>
        <el-col :lg="{ span: 1, offset: 1 }" :md="2">
          <el-button icon="RefreshLeft" @click="rotateLeft()"></el-button>
        </el-col>
        <el-col :lg="{ span: 1, offset: 1 }" :md="2">
          <el-button icon="RefreshRight" @click="rotateRight()"></el-button>
        </el-col>
        <el-col :lg="{ span: 2, offset: 6 }" :md="2">
          <el-button type="primary" @click="uploadImg()">提 交</el-button>
        </el-col>
      </el-row>
    </el-dialog>
  </div>
</template>

<script setup>
import "vue-cropper/dist/index.css";
import {VueCropper} from "vue-cropper";
import {uploadAvatar, restoreAvatar} from "@/api/system/user";
import useUserStore from "@/store/modules/user";
import defAva from "@/assets/images/profile.jpg";

const userStore = useUserStore();
const { proxy } = getCurrentInstance();

const open = ref(false);
const visible = ref(false);
const title = ref("修改头像");
// 上一张头像（切换前保存）
const prevAvatar = ref("");
const prevAvatarInvalid = ref(false);
const PREV_AVATAR_KEY = "xhzb_prev_avatar";

//图片裁剪数据
const options = reactive({
  img: userStore.avatar,     // 裁剪图片的地址
  autoCrop: true,            // 是否默认生成截图框
  autoCropWidth: 200,        // 默认生成截图框宽度
  autoCropHeight: 200,       // 默认生成截图框高度
  fixedBox: true,            // 固定截图框大小 不允许改变
  outputType: "png",         // 默认生成截图为PNG格式
  filename: 'avatar',        // 文件名称
  previews: {}               //预览数据
});

/** 编辑头像 */
function editCropper() {
  // 读取保存的上一张头像（按用户隔离）
  prevAvatar.value = localStorage.getItem(PREV_AVATAR_KEY + "_" + (userStore.id || "0")) || "";
  prevAvatarInvalid.value = false;
  // 打开时重新取一次当前头像：userStore.avatar 是异步加载的，
  // 组件初始化时 options.img 可能还是空值
  const currentAvatar = userStore.avatar;
  // 重置文件名，避免沿用上一次上传的名字
  options.filename = 'avatar';
  open.value = true;
  // OSS 头像是跨域 URL，vue-cropper 用 canvas 加载会污染画布导致空白，
  // 先转成 base64 再喂给裁剪器；本地相对路径或 base64 直接用
  if (currentAvatar && (currentAvatar.startsWith('http://') || currentAvatar.startsWith('https://'))) {
    fetch(currentAvatar)
      .then((res) => res.blob())
      .then((blob) => {
        const reader = new FileReader();
        reader.onload = () => { options.img = reader.result; };
        reader.readAsDataURL(blob);
      })
      .catch(() => { options.img = currentAvatar; });
  } else {
    options.img = currentAvatar || defAva;
  }
}
/** 打开弹出层结束时的回调 */
function modalOpened() {
  visible.value = true;
}
/** 覆盖默认上传行为 */
function requestUpload() {}
/** 向左旋转 */
function rotateLeft() {
  proxy.$refs.cropper.rotateLeft();
}
/** 向右旋转 */
function rotateRight() {
  proxy.$refs.cropper.rotateRight();
}
/** 图片缩放 */
function changeScale(num) {
  num = num || 1;
  proxy.$refs.cropper.changeScale(num);
}
/** 上传预处理 */
function beforeUpload(file) {
  if (file.type.indexOf("image/") == -1) {
    proxy.$modal.msgError("文件格式错误，请上传图片类型,如：JPG，PNG后缀的文件。");
  } else {
    const reader = new FileReader();
    reader.readAsDataURL(file);
    reader.onload = () => {
      options.img = reader.result;
      options.filename = file.name;
    };
  }
}
/** 上传图片 */
function uploadImg() {
  proxy.$refs.cropper.getCropBlob(data => {
    let formData = new FormData();
    formData.append("avatarfile", data, options.filename);
    uploadAvatar(formData).then(response => {
      open.value = false;
      // 兼容 OSS 完整 URL 与旧的本地相对路径
      options.img = response.imgUrl.startsWith('http://') || response.imgUrl.startsWith('https://')
        ? response.imgUrl
        : import.meta.env.VITE_APP_BASE_API + response.imgUrl;
      // 把本次替换掉的旧头像存为"上一张"，供下次切换
      if (userStore.avatar && userStore.avatar !== options.img) {
        localStorage.setItem(PREV_AVATAR_KEY + "_" + (userStore.id || "0"), userStore.avatar);
      }
      userStore.avatar = options.img;
      proxy.$modal.msgSuccess("修改成功");
      visible.value = false;
    });
  });
}
/** 上一张头像加载失败（旧文件已被删除） */
function onPrevAvatarError() {
  prevAvatarInvalid.value = true;
}

/** 切回上一张头像 */
function usePrevAvatar() {
  if (!prevAvatar.value) {
    proxy.$modal.msgWarning("没有可恢复的上一张头像");
    return;
  }
  proxy.$modal.confirm('确定要恢复为上一张头像吗？').then(() => {
    // 用完整 URL 调用后端恢复接口（去掉可能存在的 API 前缀）
    let avatar = prevAvatar.value;
    if (avatar.startsWith(import.meta.env.VITE_APP_BASE_API)) {
      avatar = avatar.slice(import.meta.env.VITE_APP_BASE_API.length);
    }
    return restoreAvatar(avatar);
  }).then(() => {
    // 交换：把当前头像存成"上一张"，上一张变成当前
    const current = userStore.avatar;
    localStorage.setItem(PREV_AVATAR_KEY + "_" + (userStore.id || "0"), current);
    userStore.avatar = prevAvatar.value;
    open.value = false;
    visible.value = false;
    prevAvatar.value = "";
    proxy.$modal.msgSuccess("已恢复为上一张头像");
  }).catch(() => {});
}

/** 实时预览 */
function realTime(data) {
  options.previews = data;
}
/** 关闭窗口 */
function closeDialog() {
  options.img = userStore.avatar;
  options.visible = false;
}
</script>

<style lang='scss' scoped>
.user-info-head {
  position: relative;
  display: inline-block;
  height: 120px;
}

.avatar-right-col {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  min-height: 350px;
}

// 覆盖全局 .avatar-upload-preview 的绝对定位，让预览和"上一张"区块正常上下排列
.avatar-right-col :deep(.avatar-upload-preview) {
  position: relative;
  top: auto;
  left: auto;
  transform: none;
  margin: 0 auto 12px;
  flex-shrink: 0;
}

.prev-avatar-box {
  width: 100%;
  margin-top: 12px;
  padding: 12px;
  border: 1px dashed #dcdfe6;
  border-radius: 6px;
  text-align: center;
}

.prev-avatar-label {
  font-size: 12px;
  color: #909399;
  margin-bottom: 8px;
}

.prev-avatar-img {
  width: 60px;
  height: 60px;
  border-radius: 50%;
  object-fit: cover;
  display: block;
  margin: 0 auto 10px;
}

.prev-avatar-tip {
  font-size: 12px;
  color: #e6a23c;
  line-height: 1.5;
}

// .user-info-head:hover:after {
//   content: "+";
//   position: absolute;
//   left: 0;
//   right: 0;
//   top: 0;
//   bottom: 0;
//   color: #eee;
//   background: rgba(0, 0, 0, 0.5);
//   font-size: 24px;
//   font-style: normal;
//   -webkit-font-smoothing: antialiased;
//   -moz-osx-font-smoothing: grayscale;
//   cursor: pointer;
//   line-height: 110px;
//   border-radius: 50%;
// }
</style>